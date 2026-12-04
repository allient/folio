package com.allient.folio

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.security.MessageDigest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** The smart-backup fingerprint reads one page at a time; it must stay the SHA-256 of the whole serialized notebook. */
@RunWith(AndroidJUnit4::class)
class BackupSignatureTest {
    private fun stroke(points: Int, id: String) = InkStroke("Pen", 0xFF123456.toInt(), 2f, List(points) { i -> InkPoint((i % 1000) / 1000f, (i % 7) / 7f, .5f, i * 4L) }, id = id)

    private fun wholeNotebookDigest(note: Notebook) = MessageDigest.getInstance("SHA-256").digest(serializeNotebook(note).toByteArray(Charsets.UTF_8))

    private fun pagedDigest(note: Notebook) = MessageDigest.getInstance("SHA-256").also { NotebookStorage.digestNotebook(it, note) }.digest()

    @Test fun thePagedFingerprintMatchesTheWholeNotebookOne() {
        val notes = listOf(
            Notebook(id = "none", title = "No pages", pages = emptyList()),
            Notebook(id = "one", title = "One \"page\" / ñ 🖊️", pages = listOf(NotebookPage(id = "p", strokes = listOf(stroke(3, "s"))))),
            Notebook(
                id = "many", title = "Many", tags = listOf("a", "b/c"), folderId = "f", favorite = true,
                attachments = listOf(NoteAttachment("a", "audio", "media/a.m4a", "audio/mp4")),
                pages = listOf(
                    NotebookPage(id = "p1", strokes = listOf(stroke(10, "s1")), texts = listOf(InkText(id = "t", text = "line\nbreak"))),
                    NotebookPage(id = "p2"),
                    NotebookPage(id = "p3", template = "grid", outline = "Chapter", strokes = listOf(stroke(500, "s2"), stroke(0, "s3"))),
                ),
            ),
        )
        for (note in notes) assertArrayEquals(note.id, wholeNotebookDigest(note), pagedDigest(note))
    }

    @Test fun anyEditChangesTheSignature() {
        val note = Notebook(id = "n", title = "T", pages = listOf(NotebookPage(id = "p", strokes = listOf(stroke(5, "s")))))
        fun signature(n: Notebook) = LocalBackupWorker.signature(ImportedLibrary(listOf(n), com.allient.folio.home.LibrarySettings()))
        assertEquals(signature(note), signature(note.copy()))
        assertNotEquals(signature(note), signature(note.copy(title = "U")))
        assertNotEquals(signature(note), signature(note.copy(pages = note.pages + NotebookPage(id = "q"))))
    }

    @Test fun theSignatureOfAHugeNotebookDoesNotRunOutOfMemory() {
        // 1.2 million points over 6 pages: building the whole notebook as JSON objects ran the app out of its 512 MB.
        val pages = List(6) { p -> NotebookPage(id = "p$p", strokes = List(50) { s -> stroke(4_000, "s$p-$s") }) }
        assertEquals(64, LocalBackupWorker.signature(ImportedLibrary(listOf(Notebook(id = "huge", title = "Huge", pages = pages)), com.allient.folio.home.LibrarySettings())).length)
    }
}
