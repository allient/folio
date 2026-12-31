package com.allient.folio

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.allient.folio.home.LibrarySettings
import com.allient.folio.home.NoteFolder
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
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Page-by-page backup and restore: same format as before, larger libraries, limits and verification. */
@RunWith(AndroidJUnit4::class)
class BackupStreamingTest {
    private lateinit var sandbox: File
    private lateinit var context: Context
    private lateinit var files: NotebookFiles

    @Before
    fun setUp() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val id = UUID.randomUUID().toString()
        sandbox = File(target.cacheDir, "streaming-tests-$id").apply { mkdirs() }
        context = object : ContextWrapper(target) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = File(sandbox, "files").apply { mkdirs() }
            override fun getCacheDir(): File = File(sandbox, "cache").apply { mkdirs() }
            override fun getDatabasePath(name: String): File = File(sandbox, "db/$name").apply { parentFile!!.mkdirs() }
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = target.getSharedPreferences("test-$id-$name", mode)
            override fun openOrCreateDatabase(name: String, mode: Int, factory: android.database.sqlite.SQLiteDatabase.CursorFactory?): android.database.sqlite.SQLiteDatabase =
                android.database.sqlite.SQLiteDatabase.openDatabase(getDatabasePath(name).path, factory, android.database.sqlite.SQLiteDatabase.CREATE_IF_NECESSARY)
            override fun openOrCreateDatabase(name: String, mode: Int, factory: android.database.sqlite.SQLiteDatabase.CursorFactory?, handler: android.database.DatabaseErrorHandler?): android.database.sqlite.SQLiteDatabase =
                android.database.sqlite.SQLiteDatabase.openDatabase(getDatabasePath(name).path, factory, android.database.sqlite.SQLiteDatabase.CREATE_IF_NECESSARY, handler)
        }
        files = NotebookFiles(context)
    }

    @After
    fun tearDown() {
        LocalBackupStore(context).preferences.edit().clear().commit()
        sandbox.deleteRecursively()
    }

    /** S6: about 1.2 million points (JSON far above 32 MiB) back up through the smart backup, verify and restore equal. */
    @Test
    fun aLibraryFarAbove32MiBBacksUpVerifiesAndRestoresEqual() {
        assertTrue("heap ${Runtime.getRuntime().maxMemory()}", Runtime.getRuntime().maxMemory() <= 512L * 1024 * 1024)
        val notes = listOf(heavyNote("Heavy one", 12), heavyNote("Heavy two", 12))
        assertEquals(1_200_000, notes.sumOf { note -> note.pages.sumOf { page -> page.strokes.sumOf { it.points.size } } })
        NotebookStorage(context).also { it.save(notes, LibrarySettings()); it.close() }
        val folder = File(sandbox, "backups").apply { mkdirs() }
        LocalBackupStore(context).configure(Uri.parse("content://test/tree/backups"), "Test", true)
        val outcome = LocalBackupRunner(context, LocalBackupStore(context), { DirectoryBackupFolder(folder) }).run(force = true)
        val archive = File((outcome as LocalBackupRunner.Outcome.Saved).version.id)
        val jsonBytes = zipEntries(archive).filterKeys { it.startsWith("notebooks/") }.values.sumOf { bytes ->
            ZstdInputStream(bytes.inputStream()).use { input -> val b = ByteArray(65536); var total = 0L; while (true) { val n = input.read(b); if (n < 0) break; total += n }; total }
        }
        android.util.Log.i("BackupStreamingTest", "heavy library: JSON $jsonBytes bytes, archive ${archive.length()} bytes, max heap ${Runtime.getRuntime().maxMemory()}")
        assertTrue("JSON was $jsonBytes", jsonBytes > 64L * 1024 * 1024)
        val restored = files.importLibraryBackup(Uri.fromFile(archive)).notebooks.sortedBy { it.title }
        assertEquals(notes.size, restored.size)
        notes.zip(restored).forEach { (before, after) -> assertEquals(normalized(before), normalized(after)) }
        val single = files.importBackup(Uri.fromFile(files.exportBackup(notes[0])))
        assertEquals(normalized(notes[0]), normalized(single))
    }

    @Test
    fun newArchivesKeepTheLayoutAndJsonOfTheOldWriter() {
        val note = richNote()
        val archive = files.exportLibraryBackup(listOf(note), LibrarySettings(folders = listOf(NoteFolder("f", "Folder"))))
        val entries = zipEntries(archive)
        val names = entries.keys.toList()
        assertEquals("manifest.json", names.first())
        assertEquals("notebooks/${note.id}/notebook.json.zst", names[1])
        assertEquals("library.json.zst", names[2])
        assertTrue(names.drop(3).all { it.startsWith("assets/") })
        assertEquals(3, names.size - 3)
        val text = unzstd(entries.getValue(names[1]))
        val byContent = names.drop(3).associateBy { String(entries.getValue(it)) }
        val old = oldJson(note) { path -> byContent.getValue(File(path).readText()) }
        assertEquals(old, text)

        val single = zipEntries(files.exportBackup(note))
        assertEquals(listOf("manifest.json", "notebook.json.zst"), single.keys.take(2))
    }

    /** An archive written the way 1.0.24 wrote it (whole tree, one-shot zstd, stored entries) restores the same. */
    @Test
    fun archivesFromTheOldWriterRestoreTheSame() {
        val note = richNote()
        val assets = linkedMapOf<String, ByteArray>()
        val json = oldJson(note) { path -> "assets/${File(path).name}".also { assets[it] = File(path).readBytes() } }
        val path = "notebooks/${note.id}/notebook.json.zst"
        val library = JSONObject().put("schemaVersion", 1).put("folders", JSONArray()).put("downloadedTemplates", JSONArray())
            .put("notebooks", JSONArray().put(JSONObject().put("id", note.id).put("path", path))).put("reader", JSONObject().put("version", 2).put("documents", JSONArray()))
        val archive = zip("old-library.folio", linkedMapOf("manifest.json" to manifest("library"), path to zstd(json),
            "library.json.zst" to zstd(library.toString())) + assets, stored = true)
        assertRestored(note, files.importLibraryBackup(Uri.fromFile(archive)).notebooks.single())
        val single = zip("old-single.folio", linkedMapOf("manifest.json" to manifest("notebook"), "notebook.json.zst" to zstd(json)) + assets, stored = true)
        assertRestored(note, files.importBackup(Uri.fromFile(single)))
        // Legacy forms: a .knotes ZIP with plain JSON, and a bare JSON file with a byte order mark.
        val legacy = zip("legacy.knotes", linkedMapOf("notebook.json" to json.toByteArray()) + assets)
        assertRestored(note, files.importBackup(Uri.fromFile(legacy)))
        val plain = File(sandbox, "plain.json").apply { writeText("﻿" + serializeNotebook(Notebook(title = "Plain"))) }
        assertEquals("Plain", files.importBackup(Uri.fromFile(plain)).title)
        assertEquals(emptyList<String>(), leftovers())
    }

    /** "infiniteCanvas" decides how coordinates are read, wherever the key sits. */
    @Test
    fun keyOrderDoesNotChangeWhatIsRead() {
        val json = """{"pages":[{"id":"p","strokes":[{"id":"s","brush":"Pen","points":[{"x":5000,"y":-3,"pressure":0.5}]}]}],"title":"Reordered","infiniteCanvas":true,"canvasVersion":1,"id":"n"}"""
        val note = files.importBackup(Uri.fromFile(File(sandbox, "reordered.json").apply { writeText(json) }))
        assertEquals(InkPoint(5000f, -3f, .5f), note.pages.single().strokes.single().points.single())
    }

    @Test
    fun damagedNotebookDataIsRejectedWithoutLeavingFiles() {
        val good = serializeNotebook(Notebook(title = "Cut"))
        listOf(good.dropLast(15), "{\"id\":\"x\"}", """{"id":"x","pages":[1]}""", """{"id":"x","pages":[{"strokes":[{"points":[7]}]}]}""", "not json")
            .forEach { text ->
                val file = zip("damaged.folio", linkedMapOf("assets/a.txt" to "a".toByteArray(), "notebook.json" to text.toByteArray()))
                try { files.importBackup(Uri.fromFile(file)); fail("Accepted $text") } catch (expected: Exception) {}
            }
        assertEquals(emptyList<String>(), leftovers())
    }

    @Test
    fun pageMetadataAndTotalLimitsApplyWhileStreaming() {
        val note = Notebook(title = "Limits", pages = listOf(NotebookPage(strokes = listOf(stroke(2_000)))))
        val archive = files.exportBackup(note)
        val library = files.exportLibraryBackup(listOf(note), LibrarySettings())
        listOf(BackupLimits(pageChars = 10_000), BackupLimits(totalBytes = 20_000, libraryBytes = 20_000), BackupLimits(metadataBytes = 100)).forEach { limits ->
            val small = NotebookFiles(context, limits)
            listOf<() -> Unit>({ small.exportBackup(note) }, { small.exportLibraryBackup(listOf(note), LibrarySettings()) },
                { small.importBackup(Uri.fromFile(archive)) }, { small.importLibraryBackup(Uri.fromFile(library)) }).forEach { action ->
                try { action(); fail("Accepted over $limits") } catch (expected: IllegalArgumentException) { assertNotNull(expected.findUserMessage()) }
            }
        }
        assertEquals(emptyList<String>(), leftovers())
        assertEquals("failed exports leave nothing", 2, File(context.cacheDir, "exports").listFiles()!!.size)
    }

    /** A library over the limit of one notebook is backed up, checked and restored (Crashlytics, 1.0.66). */
    @Test
    fun aLibraryMayBeLargerThanOneNotebook() {
        val notes = List(3) { Notebook(id = "n$it", title = "Note $it", pages = listOf(NotebookPage(id = "p$it", strokes = listOf(stroke(300))))) }
        val one = NotebookStorage.serializeNotebook(notes[0]).length.toLong()
        val small = NotebookFiles(context, BackupLimits(totalBytes = one * 3 / 2, libraryBytes = one * 6))
        val archive = small.exportLibraryBackup(notes, LibrarySettings())
        assertEquals(listOf("Note 0", "Note 1", "Note 2"), small.importLibraryBackup(Uri.fromFile(archive)).notebooks.map { it.title }.sorted())
        assertEquals(emptyList<String>(), leftovers())
    }

    @Test
    fun verificationRejectsAnArchiveThatDoesNotHoldTheLibrary() {
        val note = richNote()
        val archive = files.exportLibraryBackup(listOf(note), LibrarySettings())
        files.verifyLibraryBackup(archive, listOf(note))
        val entries = zipEntries(archive)
        val notebook = "notebooks/${note.id}/notebook.json.zst"
        val asset = entries.keys.first { it.startsWith("assets/") }
        val first = note.pages.first()
        fun rewritten(change: (JSONObject) -> Unit) = zstd(JSONObject(unzstd(entries.getValue(notebook))).also(change).toString())
        val tampered = mapOf(
            "a page missing" to entries + (notebook to rewritten { it.getJSONArray("pages").remove(1) }),
            "a stroke missing" to entries + (notebook to rewritten { it.getJSONArray("pages").getJSONObject(0).getJSONArray("strokes").remove(0) }),
            "a point missing" to entries + (notebook to rewritten { it.getJSONArray("pages").getJSONObject(0).getJSONArray("strokes").getJSONObject(0).getJSONArray("points").remove(0) }),
            "cut JSON" to entries + (notebook to zstd(unzstd(entries.getValue(notebook)).dropLast(20))),
            "attachment missing" to entries - asset,
            "attachment changed" to entries + (asset to "other".toByteArray()),
            "notebook missing" to entries - notebook,
        )
        assertTrue(first.strokes.isNotEmpty())
        tampered.forEach { (what, content) ->
            val file = zip("tampered.folio", LinkedHashMap(content))
            try { files.verifyLibraryBackup(file, listOf(note)); fail("Accepted: $what") }
            catch (expected: java.io.IOException) { assertEquals(what, R.string.error_backup_verify, expected.findUserMessage()?.messageRes) }
        }
    }

    @Test
    fun aBackupThatFailsVerificationKeepsThePreviousOnes() {
        NotebookStorage(context).also { it.save(listOf(richNote()), LibrarySettings()); it.close() }
        val folder = File(sandbox, "backups").apply { mkdirs() }
        val old = File(folder, "Folio-Backup-20200101-000000-000.folio").apply { writeText("previous") }
        val store = LocalBackupStore(context)
        store.configure(Uri.parse("content://test/tree/backups"), "Test", true)
        val broken = NotebookFiles(context, beforeVerify = { file -> file.writeBytes(file.readBytes().copyOf((file.length() / 2).toInt())) })
        try { LocalBackupRunner(context, store, { DirectoryBackupFolder(folder) }, files = { broken }).run(force = true); fail("Saved a broken backup") }
        catch (expected: java.io.IOException) {}
        assertEquals(listOf(old.name), folder.listFiles()!!.map { it.name })
        assertNull(store.read().signature)
        assertEquals(0L, store.read().lastSuccess)
        assertEquals(0, File(context.cacheDir, "exports").listFiles()!!.size)
    }

    @Test
    fun aSavedCopyThatDiffersFromTheArchiveIsRejected() {
        val archive = files.exportLibraryBackup(listOf(Notebook(title = "Copy")), LibrarySettings())
        val copy = File(sandbox, "copy.folio").also { archive.copyTo(it) }
        files.verifyWritten(archive, Uri.fromFile(copy))
        copy.writeBytes(copy.readBytes().dropLast(1).toByteArray())
        try { files.verifyWritten(archive, Uri.fromFile(copy)); fail("Accepted a cut copy") }
        catch (expected: java.io.IOException) { assertEquals(R.string.error_backup_verify, expected.findUserMessage()?.messageRes) }
    }

    @Test
    fun verificationRejectsWhatRestoreWouldReject() {
        val note = Notebook(title = "Checks")
        val entries = zipEntries(files.exportLibraryBackup(listOf(note), LibrarySettings()))
        fun json(bytes: ByteArray, change: JSONObject.() -> Unit) = JSONObject(String(bytes)).apply(change).toString()
        fun library(change: JSONObject.() -> Unit) = zstd(json(unzstd(entries.getValue("library.json.zst")).toByteArray(), change))
        val book = LegacyReaderJson.writeDocument(com.allient.folio.reader.ReaderDocument("b", "B", format = "pdf", path = "", contentHash = "h", folderId = "gone"))
            .put("annotations", JSONArray())
        val tampered = mapOf(
            "manifest version" to entries + ("manifest.json" to json(entries.getValue("manifest.json")) { put("formatVersion", 2) }.toByteArray()),
            "manifest compression" to entries + ("manifest.json" to json(entries.getValue("manifest.json")) { put("compression", "other") }.toByteArray()),
            "library schema" to entries + ("library.json.zst" to library { put("schemaVersion", 2) }),
            "book in a missing folder" to entries + ("library.json.zst" to library { put("reader", JSONObject().put("version", 2).put("documents", JSONArray().put(book))) }),
        )
        tampered.forEach { (what, content) ->
            val file = zip("tampered.folio", LinkedHashMap(content), stored = true)
            try { files.importLibraryBackup(Uri.fromFile(file)); fail("Restored: $what") } catch (expected: Exception) {}
            try { files.verifyLibraryBackup(file, listOf(note)); fail("Verified: $what") }
            catch (expected: java.io.IOException) { assertEquals(what, R.string.error_backup_verify, expected.findUserMessage()?.messageRes) }
        }
    }

    /** Deleting a folder for good unfiles its books in a second step, so a stored book can point to a folder that is gone. */
    @Test
    fun aBookInAFolderThatNoLongerExistsIsBackedUpUnfiledAndLeftAsItIs() {
        val books = listOf("gone" to "a", "kept" to "b").map { (folder, hash) ->
            com.allient.folio.reader.ReaderDocument(hash, hash, format = "pdf", path = "", contentHash = hash, folderId = folder)
        }
        ReaderStore(context).use { store -> books.forEach(store::saveDocument) }
        val archive = files.exportLibraryBackup(listOf(Notebook(title = "N")), LibrarySettings(folders = listOf(NoteFolder("kept", "Kept"))))
        val saved = JSONObject(unzstd(zipEntries(archive).getValue("library.json.zst"))).getJSONObject("reader").getJSONArray("documents")
        val folders = (0 until saved.length()).associate { saved.getJSONObject(it).getString("hash") to saved.getJSONObject(it).optString("folderId") }
        assertEquals(mapOf("a" to "", "b" to "kept"), folders)
        assertEquals("the stored books are not touched", setOf("gone", "kept"), ReaderStore(context).use { store -> store.documents().map { it.folderId }.toSet() })
        assertEquals(1, files.importLibraryBackup(Uri.fromFile(archive)).notebooks.size)
    }

    @Test
    fun aCancelledBackupStopsWhileExporting() {
        var verified = false
        // Only while the export's temporary files exist, and only once: nothing but the export itself can stop here.
        var cancelled = false
        cancelledRun(NotebookFiles(context, beforeVerify = { verified = true })) {
            val writing = !cancelled && File(context.cacheDir, "exports").listFiles().orEmpty().any { it.name.endsWith(".json.zst.partial") }
            writing.also { cancelled = cancelled || it }
        }
        assertFalse("export went on to verification", verified)
    }

    @Test
    fun aCancelledBackupStopsWhileVerifying() {
        var verifying = false
        var stoppedBeforeTheArchiveWasNamed = false
        cancelledRun(NotebookFiles(context, beforeVerify = { verifying = true })) {
            if (verifying) stoppedBeforeTheArchiveWasNamed = File(context.cacheDir, "exports").listFiles()!!.any { it.name.endsWith(".partial") }
            verifying
        }
        assertTrue(stoppedBeforeTheArchiveWasNamed)
    }

    private fun cancelledRun(files: NotebookFiles, cancel: () -> Boolean) {
        NotebookStorage(context).also { it.save(listOf(richNote(), heavyNote("Heavy", 2)), LibrarySettings()); it.close() }
        val folder = File(sandbox, "backups").apply { mkdirs() }
        val store = LocalBackupStore(context)
        store.configure(Uri.parse("content://test/tree/backups"), "Test", true)
        try {
            LocalBackupRunner(context, store, { DirectoryBackupFolder(folder) }, files = { files }).run(force = true) {
                if (cancel()) throw kotlin.coroutines.cancellation.CancellationException("stop")
            }
            fail("Not cancelled")
        } catch (expected: kotlin.coroutines.cancellation.CancellationException) {}
        assertEquals(0, folder.listFiles()!!.size)
        assertEquals(0, File(context.cacheDir, "exports").listFiles().orEmpty().size)
    }

    @Test
    fun leftoversOfAKilledProcessAreRemovedAndOtherFilesKept() {
        val exports = File(context.cacheDir, "exports").apply { mkdirs() }
        val scratch = File(context.cacheDir, "restore-${UUID.randomUUID()}").apply { mkdirs() }
        File(scratch, "notebook").writeText("x")
        val stale = listOf(File(exports, "${UUID.randomUUID()}.partial"), File(exports, "${UUID.randomUUID()}.json.zst.partial"))
        val others = listOf(File(exports, "Shared.folio"), File(exports, "mine.partial"), File(context.cacheDir, "restore-notes"))
        (stale + others).forEach { it.writeText("x") }
        files.exportBackup(Notebook(title = "Next"))
        assertEquals(emptyList<File>(), (stale + scratch).filter { it.exists() })
        assertEquals(others, others.filter { it.exists() })
    }

    @Test
    fun aRunningExportKeepsItsTemporaryFile() {
        val other = NotebookFiles(context)
        val busy = NotebookFiles(context, beforeVerify = { other.exportBackup(Notebook(title = "Meanwhile")) })
        assertTrue(busy.exportLibraryBackup(listOf(Notebook(title = "Busy")), LibrarySettings()).isFile)
    }

    /** A manual export that does not read back leaves nothing at a destination made for it, and never deletes any other. */
    @Test
    fun aFailedManualSaveDeletesOnlyADocumentMadeForIt() {
        val archive = files.exportLibraryBackup(listOf(Notebook(title = "Manual")), LibrarySettings())
        val picked = System.currentTimeMillis()
        fun documents(modified: (File) -> Long?) = object : SavedDocuments {
            override fun state(uri: Uri) = File(uri.path!!).let { DocumentState(it.length(), modified(it)) }
            override fun delete(uri: Uri) { check(File(uri.path!!).delete()) }
        }
        fun failedSave(content: String, modified: (File) -> Long? = { it.lastModified() }): File {
            val target = File(sandbox, "saved-${UUID.randomUUID()}.folio").apply { writeText(content) }
            try {
                NotebookFiles(context, documents = documents(modified)).saveBackup(archive, Uri.fromFile(target), picked) { target.appendText("damage") }
                fail("Accepted a damaged copy")
            } catch (expected: java.io.IOException) { assertEquals(R.string.error_backup_verify, expected.findUserMessage()?.messageRes) }
            return target
        }
        assertFalse("made by the picker", failedSave("").exists())
        assertTrue("held data before", failedSave("older backup").exists())
        assertTrue("empty but older", failedSave("") { picked - 60_000 }.exists())
        assertTrue("age unknown", failedSave("") { null }.exists())
        val good = File(sandbox, "good.folio").apply { createNewFile() }
        NotebookFiles(context, documents = documents { it.lastModified() }).saveBackup(archive, Uri.fromFile(good), picked)
        assertArrayEquals(archive.readBytes(), good.readBytes())
    }

    private fun stroke(points: Int, seed: Int = 0) = InkStroke("Pen", 0xFF000000.toInt(), 3f,
        List(points) { InkPoint(((it + seed) % 997) / 1000f, (it % 991) / 1000f, .5f, it.toLong()) }, engine = JetpackInkEngine.FORMAT)

    private fun heavyNote(title: String, pages: Int) = Notebook(title = title, pages = List(pages) { page -> NotebookPage(strokes = List(100) { stroke(500, page + it) }) })

    private fun asset(content: String, name: String): String =
        File(File(context.filesDir, "media").apply { mkdirs() }, "${UUID.randomUUID()}-$name").apply { writeText(content) }.absolutePath

    /** Every place a file path can appear: an image, a text's fonts and a note attachment. */
    private fun richNote(): Notebook {
        val image = asset("image", "a.png")
        val font = asset("font", "b.ttf")
        return Notebook(title = "Rich / \"quoted\" 😀", tags = listOf("t"), attachments = listOf(NoteAttachment(name = "c.txt", path = asset("attachment", "c.txt"), mimeType = "text/plain")),
            pages = listOf(
                NotebookPage(strokes = listOf(stroke(3), stroke(2)), images = listOf(InkImage(path = image)), texts = listOf(InkText(text = "héllo 😀", fontFiles = listOf(font))),
                    blocks = listOf(InkBlock(kind = InkBlock.Sticky, text = "note"))),
                NotebookPage(images = listOf(InkImage(path = image))),
            ))
    }

    /** What 1.0.24 wrote: the whole notebook as one tree, with every "path" replaced. */
    private fun oldJson(note: Notebook, map: (String) -> String): String {
        fun visit(value: Any) {
            if (value is JSONObject) value.keys().asSequence().toList().forEach { key ->
                val child = value.get(key)
                if (key == "path" && child is String && child.isNotBlank()) value.put(key, map(child)) else visit(child)
            } else if (value is JSONArray) (0 until value.length()).forEach { visit(value.get(it)) }
        }
        return JSONObject(serializeNotebook(note)).also(::visit).toString()
    }

    private fun manifest(type: String) = JSONObject().put("format", FolioFormat.ARCHIVE).put("formatVersion", 1).put("archiveType", type)
        .put("compression", "zip+zstd-json").put("notebookCount", 1).toString().toByteArray()
    private fun zstd(text: String) = Zstd.compress(text.toByteArray(), 3)
    private fun unzstd(bytes: ByteArray) = ZstdInputStream(bytes.inputStream()).use { String(it.readBytes()) }

    private fun zipEntries(file: File): LinkedHashMap<String, ByteArray> = LinkedHashMap<String, ByteArray>().also { entries ->
        ZipInputStream(file.inputStream()).use { zip -> while (true) { val entry = zip.nextEntry ?: break; entries[entry.name] = zip.readBytes() } }
    }

    private fun zip(name: String, entries: Map<String, ByteArray>, stored: Boolean = false) = File(sandbox, name).also { file ->
        ZipOutputStream(file.outputStream()).use { zip -> entries.forEach { (path, bytes) ->
            val entry = ZipEntry(path)
            if (stored) { entry.method = ZipEntry.STORED; entry.size = bytes.size.toLong(); entry.compressedSize = entry.size; entry.crc = CRC32().apply { update(bytes) }.value }
            zip.putNextEntry(entry); zip.write(bytes); zip.closeEntry()
        } }
    }

    private fun assertRestored(before: Notebook, after: Notebook) {
        assertEquals(normalized(before), normalized(after))
        assertEquals("image", File(after.pages[0].images.single().path).readText())
        assertEquals("font", File(after.pages[0].texts.single().fontFiles.single()).readText())
        assertEquals("attachment", File(after.attachments.single().path).readText())
    }

    /** Without what a restore changes on purpose: identities, the update time and where files live. */
    private fun normalized(note: Notebook) = note.copy(id = "", updatedAt = 0, createdAt = 0, lastViewedPageId = null,
        attachments = note.attachments.map { it.copy(id = "", path = "") },
        pages = note.pages.map { page -> page.copy(id = "",
            strokes = page.strokes.map { stroke -> stroke.copy(id = "", points = stroke.points.map { InkPoint(round(it.x), round(it.y), round(it.pressure), it.elapsedMillis) }) },
            texts = page.texts.map { it.copy(id = "", fontFiles = it.fontFiles.map { "" }) },
            images = page.images.map { it.copy(id = "", path = "") },
            blocks = page.blocks) })
    private fun round(value: Float) = Math.round(value * 10_000f) / 10_000f

    /** Files a failed or finished restore must not leave behind: JSON scratch directories. */
    private fun leftovers(): List<String> = context.cacheDir.listFiles().orEmpty().filter { it.name.startsWith("restore-") }.map { it.name }

    /** The temporary file must not be named after the title: a long non-Latin one already uses almost all of the 255 bytes a name may have. */
    @Test
    fun aLongNonLatinTitleStillExports() {
        for (title in listOf("क".repeat(69), "क".repeat(70), "漢".repeat(70))) {
            val exported = files.exportBackup(Notebook(title = title))
            assertTrue(exported.isFile && exported.length() > 0)
        }
    }
}
