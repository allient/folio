package com.allient.folio

import android.content.Context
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

/** Two devices and one folder: what reaches the other side, what is kept when both changed, and what never happens. */
@RunWith(AndroidJUnit4::class)
class FolderSyncTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var root: File
    private lateinit var shared: File
    private val media = mutableListOf<File>()

    @Before fun open() { root = File(context.cacheDir, "sync-test").apply { deleteRecursively(); mkdirs() }; shared = File(root, "shared").apply { mkdirs() } }
    @After fun close() { root.deleteRecursively(); media.forEach { it.delete() } }

    private inner class Device(name: String, val key: SealedBackup.Key? = null) : SyncLibrary {
        var notes = listOf<Notebook>(); var folders = listOf<NoteFolder>(); val gone = mutableSetOf<String>()
        var mayReplace = true; var saved = true
        val memory = File(root, "$name.json")
        override fun read() = notes to LibrarySettings(folders)
        override fun purged() = gone
        override fun settle() = saved
        override fun replace(id: String, expected: Notebook?, replacement: Notebook, copy: Notebook?): Boolean {
            if (!mayReplace || notes.firstOrNull { it.id == id } != expected) return false
            val added = listOfNotNull(copy).filter { made -> notes.none { it.id == made.id } }
            notes = if (expected == null) added + replacement + notes else added + notes.map { if (it.id == id) replacement else it }
            return true
        }
        override fun replace(expected: NoteFolder?, replacement: NoteFolder): Boolean {
            if (!mayReplace || folders.firstOrNull { it.id == replacement.id } != expected) return false
            folders = folders.filter { it.id != replacement.id } + replacement
            return true
        }
        fun sync(receive: Boolean = true, from: File = shared) = FolderSync(context, DirectorySyncFolder(from), this, SyncMemory(memory), key).run(receive).also { assertNull(it.firstFailure?.stackTraceToString(), it.firstFailure) }
        fun edit(id: String, title: String, at: Long = System.currentTimeMillis()) { notes = notes.map { if (it.id == id) it.copy(title = title, updatedAt = at) else it } }
        val titles get() = notes.filter { it.deletedAt == 0L }.map { it.title }.sorted()
        fun purge(id: String) { notes = notes.filter { it.id != id }; gone += id }
    }

    private fun stroke(x: Float) = InkStroke("Pen", 0xFF000000.toInt(), 3f, listOf(InkPoint(x, .123456789f, .5f, 0), InkPoint(.7f, .33333334f, .6f, 12)))
    private fun note(title: String, picture: Boolean = false): Notebook {
        val image = if (picture) listOf(InkImage(path = File(context.filesDir, "media/sync-test-${UUID.randomUUID()}.png").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(5000) { it.toByte() }); media += this }.path)) else emptyList()
        return Notebook(title = title, pages = listOf(NotebookPage(strokes = listOf(stroke(.1f), stroke(.2f)), images = image, texts = listOf(InkText(text = "Cell wall"))), NotebookPage()), openedAt = 77)
    }
    private val files get() = shared.list().orEmpty().toList()

    @Test fun aNotebookReachesTheOtherDeviceWithItsPicturesAndFolder() {
        val a = Device("a"); val b = Device("b")
        a.folders = listOf(NoteFolder("biology", "Biology", exam = 20900)); a.notes = listOf(note("Cells", picture = true).copy(folderId = "biology"))
        assertEquals(2, a.sync().sent)
        assertEquals(2, b.sync().received)
        val sent = a.notes.single(); val arrived = b.notes.single()
        assertEquals(sent.id, arrived.id); assertEquals(sent.pages.map { it.id }, arrived.pages.map { it.id }); assertEquals("biology", arrived.folderId)
        assertEquals(sent.pages[0].strokes.map { it.id }, arrived.pages[0].strokes.map { it.id }); assertEquals(a.folders, b.folders)
        assertNotEquals("A file of its own", sent.pages[0].images[0].path, arrived.pages[0].images[0].path)
        assertArrayEquals(File(sent.pages[0].images[0].path).readBytes(), File(arrived.pages[0].images[0].path).readBytes())
        assertEquals("When it was opened here is not told", 0L, arrived.openedAt)
        // Nothing changed: nothing is written or read again, on either side.
        val before = files.toSet()
        listOf(b, a, b).forEach { device -> assertEquals(FolderSync.Result(0, 0, 0, 0), device.sync()) }
        assertEquals(before, files.toSet())
        // Only looking at it is no change.
        b.notes = b.notes.map { it.copy(openedAt = 5, lastViewedPageId = it.pages[1].id) }
        assertEquals(0, b.sync().sent)
        // A change goes back, reuses the picture that is already there, and leaves one file for each item.
        val picture = a.notes.single().pages[0].images[0].path
        b.notes = b.notes.map { it.copy(title = "Cells and walls", updatedAt = it.updatedAt + 1, pages = it.pages.map { page -> page.copy(strokes = page.strokes + stroke(.4f)) }) }
        b.sync(); a.sync()
        assertEquals("Cells and walls", a.notes.single().title); assertEquals(3, a.notes.single().pages[0].strokes.size)
        assertEquals(picture, a.notes.single().pages[0].images[0].path); assertTrue(File(picture).isFile)
        assertEquals("What this device last saw stays", 77L, a.notes.single().openedAt)
        assertEquals(2, files.size)
        arrived.pages[0].images.forEach { media += File(it.path) }
    }

    @Test fun changesOnBothDevicesAreBothKept() {
        val a = Device("a"); val b = Device("b")
        a.notes = listOf(note("Start")); val id = a.notes.single().id
        a.sync(); b.sync()
        a.edit(id, "From A", at = 100); b.edit(id, "From B", at = 200)
        a.sync(); b.sync(); a.sync(); b.sync()
        assertEquals(listOf("From A (2)", "From B"), a.titles); assertEquals(a.titles, b.titles)
        assertEquals(a.notes.map { it.id }.toSet(), b.notes.map { it.id }.toSet())
        assertEquals("Page names stay unique", 4, a.notes.flatMap { note -> note.pages.map { it.id } }.toSet().size)
        assertEquals(2, files.size)
        // It is settled for a third device as well.
        val c = Device("c"); c.sync(); assertEquals(a.titles, c.titles)
        assertEquals(FolderSync.Result(0, 0, 0, 0), a.sync())
    }

    @Test fun aDeletionElsewhereWaitsInTrashAndNeverBeatsAChange() {
        val a = Device("a"); val b = Device("b")
        a.notes = listOf(note("Old"), note("Changed")); val (old, changed) = a.notes.map { it.id }
        a.sync(); b.sync()
        a.purge(old); a.purge(changed); b.edit(changed, "Changed later")
        a.sync(); b.sync()
        assertTrue("In Trash, not gone", b.notes.single { it.id == old }.deletedAt > 0)
        assertEquals(listOf("Changed later"), b.titles)
        a.sync()
        assertEquals(listOf("Changed later"), a.titles); assertTrue(a.notes.none { it.id == old })
        // Taken out of Trash again, it comes back everywhere.
        b.notes = b.notes.map { it.copy(deletedAt = 0) }
        b.sync(); a.sync()
        assertEquals(listOf("Changed later", "Old"), a.titles)
    }

    @Test fun aNotebookMissingWithoutADeletionIsBroughtBack() {
        val a = Device("a"); a.notes = listOf(note("Kept")); a.sync()
        a.notes = emptyList(); a.sync()
        assertEquals(listOf("Kept"), a.titles)
    }

    @Test fun nothingIsReplacedWhileANotebookIsOpen() {
        val a = Device("a"); val b = Device("b")
        a.notes = listOf(note("One")); val id = a.notes.single().id
        a.sync(); b.sync(); a.edit(id, "Two"); a.sync()
        b.mayReplace = false; assertEquals(1, b.sync().waiting); assertEquals(listOf("One"), b.titles)
        assertEquals(1, b.sync(receive = false).waiting)
        b.mayReplace = true; b.sync(); assertEquals(listOf("Two"), b.titles)
    }

    @Test fun anUnsavedLibraryIsNotSyncedNorNotedDown() {
        val a = Device("a"); a.notes = listOf(note("Draft")); a.saved = false
        try { a.sync(); fail() } catch (_: UserStateException) { }
        assertTrue(files.isEmpty()); assertFalse(a.memory.exists())
    }

    @Test fun halfArrivedAndForeignFilesAreLeftAlone() {
        val a = Device("a"); val b = Device("b")
        a.notes = listOf(note("Whole"), note("Half")); a.sync()
        val half = shared.listFiles()!!.single { it.name.contains(a.notes[1].id) }; val whole = half.readBytes()
        half.writeBytes(whole.copyOf(whole.size / 2)); File(shared, "my list.txt").writeText("mine")
        val result = FolderSync(context, DirectorySyncFolder(shared), b, SyncMemory(b.memory)).run()
        assertEquals(1, result.failed); assertEquals(listOf("Whole"), b.titles)
        half.writeBytes(whole); b.sync()
        assertEquals(listOf("Half", "Whole"), b.titles); assertEquals("mine", File(shared, "my list.txt").readText())
    }

    @Test fun aLockedFolderOpensOnlyWithItsPassword() {
        val key = SealedBackup.key("a long password", rounds = 1000)
        val a = Device("a", key); a.notes = listOf(note("Secret title")); a.sync()
        assertTrue(shared.listFiles()!!.all { it.inputStream().use(SealedBackup::isSealed) })
        val marker = SyncMarker.read(org.json.JSONObject(SyncMarker.of(key).json().toString()))
        assertNull(marker.key("another password"))
        val b = Device("b", marker.key("a long password")); b.sync()
        assertEquals(listOf("Secret title"), b.titles)
        val c = Device("c")
        try { c.sync(); fail() } catch (_: SealedBackup.WrongPassword) { }
        assertTrue(c.notes.isEmpty())
    }

    @Test fun losingWhatWasNotedDownLosesNothing() {
        val a = Device("a"); val b = Device("b")
        a.notes = listOf(note("Same")); a.sync(); b.sync()
        a.memory.delete(); b.memory.writeText("{broken")
        assertEquals(0, a.sync().copies); assertEquals(0, b.sync().copies)
        assertEquals(1, a.notes.size); assertEquals(1, b.notes.size); assertEquals(1, files.size)
    }
}
