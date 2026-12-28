package com.allient.folio

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import com.allient.folio.home.LibrarySettings
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.UUID

/** An own cover picture goes wherever its notebook goes: a Folio file, a library backup, the sync folder. */
class NotebookCoverFilesTest {
    private lateinit var sandbox: File
    private lateinit var context: Context
    private lateinit var files: NotebookFiles
    private lateinit var covers: CustomTemplates

    @Before fun setUp() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        sandbox = File(target.cacheDir, "cover-tests-${UUID.randomUUID()}").apply { mkdirs() }
        context = object : ContextWrapper(target) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = File(sandbox, "files").apply { mkdirs() }
            override fun getCacheDir(): File = File(sandbox, "cache").apply { mkdirs() }
        }
        files = NotebookFiles(context)
        covers = CustomTemplates(context, files, CustomTemplates.COVERS)
    }

    @After fun tearDown() { sandbox.deleteRecursively() }

    private fun added(): File {
        val picture = File(sandbox, "${UUID.randomUUID()}.png")
        Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }.also { bitmap -> picture.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        return covers.addCover(covers.stage(Uri.fromFile(picture)), .15f, 0f, .85f, 1f)
    }

    private fun covered() = Notebook(title = "Covered").withCover(covers.noteCover(NotebookCovers.OWN + added().path))

    @Test fun aCoverHasTheShapeOfABookAndTheNoteItsOwnCopy() {
        val cover = added()
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeFile(cover.path, it) }
        assertEquals(NotebookCovers.SHAPE, size.outHeight.toFloat() / size.outWidth, .01f)
        val choice = covers.noteCover(NotebookCovers.OWN + cover.path)
        val copy = File(checkNotNull(NotebookCovers.ownImage(choice)))
        assertNotEquals(cover.path, copy.path)
        assertEquals("One copy serves every note", choice, covers.noteCover(NotebookCovers.OWN + cover.path))
        assertEquals("The note's copy is not copied again", choice, covers.noteCover(choice))
        assertTrue(com.allient.folio.home.OwnCovers.isChosen(choice, cover.path))
        covers.delete(cover.name)
        assertTrue("Deleting the cover changes no note", copy.isFile)
        assertEquals("art:cat", covers.noteCover("art:cat"))
    }

    @Test fun aFolioFileAndABackupBringTheCover() {
        val note = covered(); val bytes = File(note.coverImage).readBytes()
        val alone = files.importBackup(Uri.fromFile(files.exportBackup(note)))
        assertNotEquals(note.coverImage, alone.coverImage)
        assertArrayEquals(bytes, File(alone.coverImage).readBytes())
        val drawn = Notebook(title = "Drawn").withCover("art:waves")
        val archive = files.exportLibraryBackup(listOf(note, drawn), LibrarySettings())
        files.verifyLibraryBackup(archive, listOf(note, drawn))
        val restored = files.importLibraryBackup(Uri.fromFile(archive)).notebooks
        assertArrayEquals(bytes, File(restored.single { it.title == "Covered" }.coverImage).readBytes())
        assertEquals("art:waves", restored.single { it.title == "Drawn" }.cover)
        assertTrue(files.estimateLibraryBackupBytes(listOf(note)) > files.estimateLibraryBackupBytes(listOf(note.withCover(""))) + bytes.size / 2)
    }

    @Test fun theSyncFolderBringsTheCover() {
        val note = covered(); val bytes = File(note.coverImage).readBytes()
        val file = files.exportSynced(note, "{}", { "a".repeat(64) }) {}
        val read = files.importSynced(file, files.newMediaFolder(), { null }) {}
        assertArrayEquals(bytes, File(read.coverImage).readBytes())
        assertEquals("A file that is here already is not written again", note.coverImage, files.importSynced(file, files.newMediaFolder(), { File(note.coverImage) }) {}.coverImage)
    }
}
