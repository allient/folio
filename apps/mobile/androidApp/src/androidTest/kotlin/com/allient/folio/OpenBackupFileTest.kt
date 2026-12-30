package com.allient.folio

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.content.FileProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.allient.folio.home.LibrarySettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.UUID

/** A tap on a Folio file in a file manager opens it with Folio: a note comes in, a whole backup is asked first. */
class OpenBackupFileTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val title = "Opened ${UUID.randomUUID()}"

    private fun offered(address: String, type: String) = context.packageManager
        .queryIntentActivities(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(address), type).addCategory(Intent.CATEGORY_DEFAULT), 0).any { it.activityInfo.packageName == context.packageName }

    @Test fun fileManagersOfferFolio() {
        // The system's own file app names the file in its address; others give only a number.
        assertTrue(offered("content://com.android.externalstorage.documents/document/primary%3AFolio%2FFolio-Backup-20261230-101500-123.folio", "application/octet-stream"))
        assertTrue(offered("content://media/external/file/1234", "application/octet-stream"))
        assertTrue(offered("content://files/a/My.old.notes.knotes", "application/zip"))
        assertTrue(offered("content://files/7", "application/vnd.folio.archive+zip"))
        assertTrue("Only files", !offered("content://files/7", "image/png"))
    }

    @Test fun aNoteComesInAtOnce() = opening(NotebookFiles(context).exportBackup(note())) { await("the note") { mine().size == 1 } }

    @Test fun aWholeBackupIsAskedFirst() {
        val backup = NotebookFiles(context).exportLibraryBackup(listOf(note()), LibrarySettings())
        opening(backup) {
            press(R.string.editor_cancel)
            Thread.sleep(1500)
            assertEquals("Nothing comes in without a yes", 0, mine().size)
        }
        opening(NotebookFiles(context).exportLibraryBackup(listOf(note()), LibrarySettings())) {
            press(R.string.restore_password_open)
            await("the restored note") { mine().size == 1 }
        }
    }

    private fun note() = Notebook(title = title, pages = listOf(NotebookPage()))
    private fun mine() = NotebookStorage(context).load().filter { it.title.startsWith(title) }

    private fun opening(file: File, check: () -> Unit) {
        val before = NotebookStorage(context).load().map { it.id }.toSet()
        try {
            val intent = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .setDataAndType(FileProvider.getUriForFile(context, "${context.packageName}.files", file), "application/octet-stream")
            ActivityScenario.launch<MainActivity>(intent).use { check() }
        } finally {
            val storage = NotebookStorage(context); val now = storage.load()
            assertTrue("Nothing that was there is lost", now.map { it.id }.containsAll(before))
            storage.save(now.filterNot { it.title.startsWith(title) }); file.delete()
        }
    }

    private fun press(text: Int) {
        val label = context.getString(text)
        fun find(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? = when {
            node == null -> null
            node.text?.toString() == label -> generateSequence(node) { it.parent }.first { it.isClickable }
            else -> (0 until node.childCount).firstNotNullOfOrNull { find(node.getChild(it)) }
        }
        await(label) { find(instrumentation.uiAutomation.rootInActiveWindow)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true }
    }

    private fun await(what: String, done: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 30_000
        while (SystemClock.uptimeMillis() < deadline) { if (done()) return; Thread.sleep(300) }
        error("No $what")
    }
}
