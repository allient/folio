package com.allient.folio

import android.util.AtomicFile
import android.content.Context
import android.content.ContentValues
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID

internal data class InkPoint(val x: Float, val y: Float, val pressure: Float, val elapsedMillis: Long = 0)

internal data class InkStroke(
    val brush: String,
    val color: Int,
    val width: Float,
    val points: List<InkPoint>,
    val id: String = UUID.randomUUID().toString(),
    val layerId: String = "ink",
    val tags: List<String> = emptyList(),
    val filled: Boolean = false,
    val engine: String = "legacy",
    val lineStyle: String = "solid",
    val fillColor: Int? = null,
    val texture: Float = .65f,
    val grain: Float = 1f,
    val angle: Float = 0f,
    val variant: String = "",
) {
    /** Where the stroke is on the page, worked out once and kept with the stroke: drawing skips what is out of view. */
    val bounds: StrokeBounds by lazy(LazyThreadSafetyMode.PUBLICATION) { StrokeBounds.of(points) }
}

/** The smallest box around a stroke's points, in page fractions. */
internal class StrokeBounds(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    companion object {
        fun of(points: List<InkPoint>): StrokeBounds {
            if (points.isEmpty()) return StrokeBounds(0f, 0f, 0f, 0f)
            var left = Float.MAX_VALUE; var top = Float.MAX_VALUE; var right = -Float.MAX_VALUE; var bottom = -Float.MAX_VALUE
            for (p in points) { if (p.x < left) left = p.x; if (p.x > right) right = p.x; if (p.y < top) top = p.y; if (p.y > bottom) bottom = p.y }
            return StrokeBounds(left, top, right, bottom)
        }
    }
}

internal data class InkLayer(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val visible: Boolean = true,
    val locked: Boolean = false,
)

internal data class InkText(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val x: Float = .15f,
    val y: Float = .15f,
    val size: Float = 22f,
    val color: Int = 0xFF252525.toInt(),
    val layerId: String = "ink",
    val font: String = "Sans",
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val alignment: String = "Start",
    val lineSpacing: Float = 1f,
    val kind: String = "plain",
    val target: String = "",
    val boxWidth: Float = .32f,
    val rotation: Float = 0f,
    val flipX: Boolean = false,
    val flipY: Boolean = false,
    /** Stacking order within the layer; see PageOrder. */
    val z: Float = 3f,
    /**
     * Font files under the app's media folder that draw this text (an imported document's own faces): the first is the
     * primary face, the rest are fallbacks for characters it lacks. Empty means the built-in [font]. [font] stays a
     * built-in name and is used when the files are missing and by versions that don't know this field.
     */
    val fontFiles: List<String> = emptyList(),
)

internal data class InkImage(
    val id: String = UUID.randomUUID().toString(),
    val path: String,
    val x: Float = .1f,
    val y: Float = .1f,
    val width: Float = .6f,
    val height: Float = .4f,
    val layerId: String = "ink",
    val rotation: Float = 0f,
    val flipX: Boolean = false,
    val flipY: Boolean = false,
    /** Stacking order within the layer; see PageOrder. */
    val z: Float = 0f,
)

/**
 * Tables, sticky notes and study covers ([StudyCovers]). Geometry is page-normalised like images; a table's rows and columns
 * are fractions of its height and width. A cover is stored with no header row or column and a border, so a version that
 * does not know covers draws it as a plain filled box.
 */
internal data class InkBlock(
    val id: String = UUID.randomUUID().toString(),
    val kind: String,
    val x: Float = .2f,
    val y: Float = .2f,
    val width: Float = .5f,
    val height: Float = .3f,
    val layerId: String = "ink",
    /** Table body fill (0 = none) or sticky-note colour. */
    val fill: Int = 0,
    val text: String = "",
    val textSize: Float = 16f,
    val rows: List<Float> = emptyList(),
    val columns: List<Float> = emptyList(),
    val headerRow: Boolean = true,
    val headerColumn: Boolean = true,
    val borderWidth: Float = 3f,
    val borderColor: Int = 0xFF8E8E93.toInt(),
    val headerFill: Int = 0xFFC0C0C3.toInt(),
    /** Merged cell ranges as [firstRow, firstColumn, lastRow, lastColumn]. */
    val merges: List<List<Int>> = emptyList(),
    /** Stacking order within the layer; see PageOrder. */
    val z: Float = 1f,
    /** A sticky note's text colour; 0 = the default dark ink. JSON `textColor`, written only when set. */
    val textColor: Int = 0,
    /** A study cover's flashcard schedule (SpacedRepetition.encode); JSON `review`, written only when set. */
    val review: String = "",
    /** A sticky note shown as a code block (monospace, line numbers, coloured keywords); JSON `code`, written only when set. Older versions show a plain note. */
    val code: Boolean = false,
) { companion object { const val Table = "table"; const val Sticky = "sticky"; const val Cover = StudyCovers.KIND } }

internal data class NoteAttachment(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val path: String,
    val mimeType: String,
    /** A recording's ink: stroke id to the milliseconds into the recording at which it was begun. Written only when set. */
    val inkTimes: Map<String, Long> = emptyMap(),
)

/** The stroke the pen just added: [after] is [before] with one stroke on the end. Erasing, moving and pasting are not writing. */
internal fun appendedStroke(before: List<InkStroke>, after: List<InkStroke>): InkStroke? =
    after.lastOrNull()?.takeIf { after.size == before.size + 1 && after.getOrNull(after.size - 2) === before.lastOrNull() }

internal data class NotebookPage(
    val id: String = UUID.randomUUID().toString(),
    val strokes: List<InkStroke> = emptyList(),
    val template: String = "blank",
    val layers: List<InkLayer> = listOf(InkLayer(id = "ink", name = "Layer 1")),
    val texts: List<InkText> = emptyList(),
    val images: List<InkImage> = emptyList(),
    val outline: String = "",
    val blocks: List<InkBlock> = emptyList(),
    /** "beige", "dark" or a "#RRGGBB" ([com.allient.folio.PagePaper]); empty is white, and so is anything else. Written only when set. */
    val paperColor: String = "",
)

internal data class Notebook(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val updatedAt: Long = System.currentTimeMillis(),
    val pages: List<NotebookPage> = listOf(NotebookPage()),
    val tags: List<String> = emptyList(),
    val attachments: List<NoteAttachment> = emptyList(),
    val folderId: String? = null,
    val favorite: Boolean = false,
    val openedAt: Long = 0,
    val lastViewedPageId: String? = null,
    /** Fixed at creation: one unbounded surface, distinct from paged notebooks. */
    val infiniteCanvas: Boolean = false,
    val canvasVersion: Int = 1,
    val pins: List<CanvasPin> = emptyList(),
    val createdAt: Long = updatedAt,
    /** Soft delete: > 0 means the notebook is in Trash. Pages and media are kept until it is deleted permanently. */
    val deletedAt: Long = 0,
    /**
     * Page height / width for every page, set when a landscape document is imported ([WIDE_PAGE_ASPECT_RANGE]).
     * 0 means the device's own portrait page. Written only when set, so older versions read a normal notebook.
     */
    val pageAspect: Float = 0f,
)

/** Page shapes a notebook may have besides the default portrait one: wide pages, from 1:4 to square. */
internal val WIDE_PAGE_ASPECT_RANGE = .25f..1f

/** Page height / width in the reference page units imports and exports use: 1920 / 1200 for the portrait page. */
internal fun pageHeightRatio(pageAspect: Float): Float = if (pageAspect in WIDE_PAGE_ASPECT_RANGE) pageAspect else 1.6f

/** The wide page shape for a document page of [width] × [height], or 0 when the page is portrait (normal pages). */
internal fun landscapePageAspect(width: Int, height: Int): Float =
    if (width > height && width > 0 && height > 0) (height.toFloat() / width).coerceIn(WIDE_PAGE_ASPECT_RANGE) else 0f

/** Imported pages and the page shape they were laid out for ([Notebook.pageAspect], 0 = portrait). */
internal class ImportedPages(val pages: List<NotebookPage>, val pageAspect: Float = 0f) : List<NotebookPage> by pages

/** The notebook's own page shape, or null for the device's portrait page. */
internal val Notebook.widePageAspect: Float? get() = pageAspect.takeIf { !infiniteCanvas && it in WIDE_PAGE_ASPECT_RANGE }

/** What [NotebookStorage.openBackupSnapshot] returns; [library] can be read only until this is closed. */
internal class BackupSnapshot(private val copy: SQLiteDatabase, private val directory: File, val library: ImportedLibrary) : java.io.Closeable {
    override fun close() {
        try { copy.close() } finally { directory.deleteRecursively() }
    }
}

/** The library as one read found it. [NotebookStorage.adopt] makes it what later [NotebookStorage.saveChanges] calls compare with. */
internal class LoadedLibrary(
    val notebooks: List<Notebook>,
    val library: com.allient.folio.home.LibrarySettings,
    /** Notebooks whose rows must be written again even if unchanged (ids made up on read, or a migrated shape). */
    val rewrite: Set<String>,
    val revisions: Map<String, Long>,
)

internal class NotebookStorage(context: Context) {
    private val file = AtomicFile(File(context.filesDir, "knotes-notebooks.json"))
    val databaseFile: File = context.getDatabasePath("knotes.db")
    private val helper = Database(context.applicationContext)
    /**
     * A notebook as this instance last read or wrote it, and the revision its rows had then. A notebook equal to [note]
     * (normally the same instance) is not written again. No serialized copy is kept: holding every page's JSON doubled
     * the memory a large library needs. With [rewrite], the rows differ from [note] and are all written next time.
     */
    private class Known(val note: Notebook, val revision: Long, val rewrite: Boolean = false)
    /** Where later changes to a notebook go after it was saved as a copy: the copy, and its new page ids. */
    private class Redirect(val copyId: String, val revision: Long, val pageIds: Map<String, String>)
    private val known = mutableMapOf<String, Known>()
    private val redirects = mutableMapOf<String, Redirect>()
    private var knownLibrary = com.allient.folio.home.LibrarySettings()
    private var hasBaseline = false

    /** Non-null means existing storage could not be read; save is blocked to preserve it. */
    var loadError: String? = null
        private set

    /**
     * The reader's notebook editor has its own connection, so a page row can change between two of its read chunks.
     * Such a torn read fails to parse; reading again then sees the finished write. Corrupt data fails every attempt.
     */
    fun load(): List<Notebook> = synchronized(LOCK) {
        val result = loadWithRetry() ?: return emptyList()
        remember(result)
        result.notebooks
    }

    /** The library and its settings, without changing what this instance compares its saves with. Null: see [loadError]. */
    fun read(): LoadedLibrary? = synchronized(LOCK) {
        val result = loadWithRetry() ?: return null
        try {
            LoadedLibrary(result.notebooks, readLibrary(helper.readableDatabase), result.rewrite, result.revisions)
        } catch (error: Exception) {
            loadError = error.message ?: "Could not read saved notebooks"
            null
        }
    }

    /** Takes [loaded] as what this instance's list shows from now on. */
    fun adopt(loaded: LoadedLibrary) {
        remember(loaded)
        knownLibrary = loaded.library
        hasBaseline = true
    }

    private fun remember(loaded: LoadedLibrary) {
        known.clear()
        redirects.clear()
        loaded.notebooks.forEach { known[it.id] = Known(it, loaded.revisions[it.id] ?: 0, it.id in loaded.rewrite) }
    }

    /**
     * The reader's notebook editor has its own connection, and a backup may read while a page is written. A torn read
     * fails to parse; reading again then sees the finished write. Corrupt data fails every attempt.
     */
    private fun loadWithRetry(): LoadedLibrary? {
        val result = loadOnce()
        if (result != null || loadErrorIsMemory) return result
        // One retry only: a big corrupt library would otherwise take several times as long to fail.
        Thread.sleep(300)
        return loadOnce()
    }
    private var loadErrorIsMemory = false

    /** A failure leaves everything this instance knows as it was. */
    private fun loadOnce(): LoadedLibrary? = try {
        loadErrorIsMemory = false
        val db = helper.writableDatabase
        migrateLegacy(db)
        val notes = mutableListOf<Notebook>()
        val rewrite = mutableSetOf<String>()
        db.query("notebooks", arrayOf("id", "payload"), null, null, null, null, "updated_at DESC").use { rows ->
            while (rows.moveToNext()) {
                val id = rows.getString(0)
                val json = JSONObject(rows.getString(1))
                // Each page is streamed from SQLite and turned into a NotebookPage before the next one is read, so the
                // peak is one page of compact points, not every page's JSON text and tree at once (that ran out of memory).
                val pages = mutableListOf<NotebookPage>()
                db.query("pages", arrayOf("id", "length(payload)"), "notebook_id = ?", arrayOf(id), null, null, "position ASC").use { pageRows ->
                    while (pageRows.moveToNext()) {
                        val pageJson = PageReader(db, pageRows.getString(0), pageRows.getLong(1)).use { readPageJson(it) }
                        pages += readPage(pageJson, json)
                        // A page whose elements got new random ids (none were stored) is written on the first save so the
                        // ids stay the same from then on, as before.
                        if (lacksIds(pageJson)) rewrite += id
                    }
                }
                val note = readNote(json, pages)
                // So is a notebook that reading migrated to a newer shape.
                if (note.infiniteCanvas && json.optInt("canvasVersion", 0) == 0) rewrite += id
                notes.add(note)
            }
        }
        loadError = null
        LoadedLibrary(notes, com.allient.folio.home.LibrarySettings(), rewrite, notes.associate { it.id to revisionOf(it.id) })
    } catch (error: Exception) {
        loadError = error.message ?: "Could not read saved notebooks"
        null
    } catch (error: OutOfMemoryError) {
        // Fail like any unreadable library (saving stays blocked, so nothing is overwritten) instead of crashing on every start.
        AppAnalytics.recordError(error, "notebook-load")
        loadErrorIsMemory = true
        loadError = "Not enough memory to open your notebooks. Your notes are safe on this device."
        null
    }

    /**
     * Streams a page's JSON from SQLite in small substr chunks. SQLite's CursorWindow cannot hold an arbitrarily large
     * row, and building the whole text first ran out of memory on large pages; length/substr count characters.
     */
    internal class PageReader(
        private val db: SQLiteDatabase, private val pageId: String, private val characterCount: Long,
        /** The reader store reads its large rows the same way, from its own table. */
        private val table: String = "pages", private val key: String = "id",
    ) : java.io.Reader() {
        private var chunk = ""
        private var index = 0
        private var offset = 1L
        // Big pages are read in big chunks (see BIG_CHUNK), unless the phone cannot give a window that large.
        private var big = android.os.Build.VERSION.SDK_INT >= 28 && characterCount > CHUNK * 2
        init { require(characterCount in 1..Int.MAX_VALUE.toLong()) { "Invalid notebook page size" } }
        override fun read(buffer: CharArray, start: Int, length: Int): Int {
            if (length == 0) return 0
            if (index >= chunk.length) {
                if (offset > characterCount) return -1
                val size = if (big) BIG_CHUNK else CHUNK
                val sql = "SELECT substr(payload, ?, ?) FROM $table WHERE $key = ?"
                val args = arrayOf(offset.toString(), size.toString(), pageId)
                val row = if (!big || android.os.Build.VERSION.SDK_INT < 28) db.rawQuery(sql, args) else try {
                    bigWindowQuery(sql, args)
                } catch (error: Exception) {
                    // No room for such a window: the small chunks always fit.
                    big = false
                    db.rawQuery(sql, arrayOf(offset.toString(), CHUNK.toString(), pageId))
                }
                val used = if (big) BIG_CHUNK else CHUNK
                row.use { cursor ->
                    check(cursor.moveToFirst()) { "Notebook page disappeared while reading" }
                    val next = cursor.getString(0)
                    check(!next.isNullOrEmpty()) { "Notebook page could not be read completely" }
                    chunk = next
                }
                index = 0; offset += used
            }
            val count = minOf(length, chunk.length - index)
            chunk.toCharArray(buffer, start, index, index + count)
            index += count
            return count
        }
        override fun close() { chunk = "" }

        /** The query on a window of its own that holds a whole chunk even at 4 bytes a character. */
        @androidx.annotation.RequiresApi(28)
        private fun bigWindowQuery(sql: String, args: Array<String>): android.database.Cursor {
            val window = android.database.CursorWindow("page", BIG_CHUNK * 4 + 65_536)
            return db.rawQueryWithFactory({ _, driver, editTable, query -> android.database.sqlite.SQLiteCursor(driver, editTable, query).also { it.window = window } }, sql, args, table)
        }
        // SQLite finds a substr offset by walking the row from its start, so small chunks made large pages quadratic
        // (minutes for a heavy library). 256K characters stay well inside the 2 MB CursorWindow even as 3-byte UTF-8.
        // A page of tens of millions of characters (a canvas of ten thousand strokes) took seconds in 150 queries that each
        // walked the row; 2 million characters at a time take a fifth of that (measured: 3.8 s against 0.7 s).
        companion object { const val CHUNK = 262_144L; const val BIG_CHUNK = 2_000_000L }
    }

    /**
     * Replaces the whole stored library with [notebooks]: every other row is deleted. The app never calls this, because
     * another writer's notebooks would be lost; it saves with [saveChanges].
     */
    fun save(notebooks: List<Notebook>, library: com.allient.folio.home.LibrarySettings? = null): Unit = synchronized(LOCK) {
        check(loadError == null) { "Saved notebooks could not be loaded. Original data preserved: $loadError" }
        requireUniqueIds(notebooks)
        val pageIds = notebooks.flatMap { note -> note.pages.map { it.id } }
        require(pageIds.distinct().size == pageIds.size) { "Page IDs must be unique across notebooks" }
        val db = helper.writableDatabase
        migrateLegacy(db)
        val changed = mutableSetOf<String>()
        db.beginTransaction()
        try {
            val noteIds = notebooks.mapTo(HashSet()) { it.id }
            val keptPages = pageIds.toHashSet()
            ids(db, "SELECT id FROM pages").filterNot { it in keptPages }.forEach { db.delete("pages", "id = ?", arrayOf(it)) }
            ids(db, "SELECT id FROM notebooks").filterNot { it in noteIds }.forEach { db.delete("notebooks", "id = ?", arrayOf(it)); changed += it }
            val writes = notebooks.filter { note ->
                val before = known[note.id]
                before?.let { requireSameType(it.note, note) }
                before == null || before.rewrite || before.note != note
            }
            // Pages that left a notebook go first, so a page moved between two of them keeps its id.
            writes.forEach { deleteLeftPages(db, it) }
            writes.forEach { note ->
                val before = known[note.id]
                writeRows(db, note, before?.takeIf { !it.rewrite }?.note)
                if (before == null || !sameContent(note, before.note)) changed += note.id
            }
            if (library != null) writeLibrary(db, library)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        bump(changed)
        known.clear()
        redirects.clear()
        notebooks.forEach { known[it.id] = Known(it, revisionOf(it.id)) }
        library?.let { knownLibrary = it }
    }

    /**
     * Writes only what differs between what this instance last read or wrote and [notebooks] and [library], so another
     * writer's changes stay. Returns true when the stored library is now not what was passed, and should be read again.
     *
     * - A notebook someone else changed or removed meanwhile is left as it is; this one is added as a copy named by
     *   [copyTitle] (nothing is added when only "last opened" differs).
     * - A notebook or folder is deleted only when it is missing from the list, is in [trashed] (this instance last saw
     *   it in Trash) and nobody else changed it.
     */
    fun saveChanges(
        notebooks: List<Notebook>, library: com.allient.folio.home.LibrarySettings,
        trashed: Set<String>, copyTitle: (String) -> String,
    ): Boolean = synchronized(LOCK) {
        check(hasBaseline) { "Saved notebooks were not loaded. Original data preserved." }
        requireUniqueIds(notebooks)
        val db = helper.writableDatabase
        migrateLegacy(db)
        var diverged = false
        val changed = mutableSetOf<String>()
        /** Notebooks to write in place, with what their rows hold now (null: write every page). */
        val inPlace = mutableListOf<Pair<Notebook, Notebook?>>()
        val copies = mutableMapOf<String, Pair<Notebook, Map<String, String>>>()
        val untouched = mutableListOf<Notebook>()
        val removed = mutableListOf<String>()
        /** Written notebooks of which a page got a new id: their rows differ from the list. */
        val renamed = mutableSetOf<String>()
        db.beginTransaction()
        try {
            fun unchangedSince(id: String, revision: Long) = revisionOf(id) == revision && exists(db, id)
            notebooks.forEach { note ->
                val before = known[note.id]
                val redirect = redirects[note.id]
                if (before != null && !before.rewrite && before.note == note) return@forEach
                before?.let { requireSameType(it.note, note) }
                when {
                    redirect != null -> {
                        diverged = true
                        val reuse = unchangedSince(redirect.copyId, redirect.revision)
                        copies[note.id] = asCopy(note, if (reuse) redirect.copyId else UUID.randomUUID().toString(),
                            if (reuse) redirect.pageIds else emptyMap(), copyTitle)
                    }
                    before == null && !exists(db, note.id) -> inPlace += note to null
                    before != null && unchangedSince(note.id, before.revision) -> inPlace += note to before.note.takeIf { !before.rewrite }
                    else -> {
                        diverged = true
                        val onlyViewed = before != null && note.copy(openedAt = before.note.openedAt, lastViewedPageId = before.note.lastViewedPageId) == before.note
                        if (onlyViewed) untouched += note else copies[note.id] = asCopy(note, UUID.randomUUID().toString(), emptyMap(), copyTitle)
                    }
                }
            }
            val listed = notebooks.mapTo(HashSet()) { it.id }
            known.forEach { (id, before) ->
                if (id in listed) return@forEach
                val redirect = redirects[id]
                val target = redirect?.copyId ?: id
                if (id in trashed && unchangedSince(target, redirect?.revision ?: before.revision)) {
                    db.delete("pages", "notebook_id = ?", arrayOf(target))
                    db.delete("notebooks", "id = ?", arrayOf(target))
                    changed += target
                } else diverged = true
                removed += id
            }
            val writes = inPlace + copies.values.map { it.first to null }
            // Pages that left a notebook go first, so a page moved between two written notebooks keeps its id.
            writes.forEach { (note, _) -> deleteLeftPages(db, note) }
            writes.forEach { (note, before) ->
                // A copy has no known notebook under its id, and always counts as a change.
                val seen = known[note.id]?.note
                if (writeRows(db, note, before, seen)) { diverged = true; renamed += note.id }
                if (seen == null || !sameContent(note, seen)) changed += note.id
            }
            if (library != knownLibrary) {
                val stored = readLibrary(db)
                val merged = mergeLibrary(knownLibrary, library, stored, trashed)
                if (merged != stored) writeLibrary(db, merged)
                if (merged.folders.toSet() != library.folders.toSet() || merged.downloaded != library.downloaded) diverged = true
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        // Only after the commit: a failed save leaves what this instance knows as it was.
        bump(changed)
        inPlace.forEach { (note, _) -> known[note.id] = Known(note, revisionOf(note.id), note.id in renamed) }
        val originals = notebooks.associateBy { it.id }
        copies.forEach { (id, copy) ->
            known[id] = Known(originals.getValue(id), STALE)
            redirects[id] = Redirect(copy.first.id, revisionOf(copy.first.id), copy.second)
        }
        untouched.forEach { known[it.id] = Known(it, STALE) }
        removed.forEach { known.remove(it); redirects.remove(it) }
        knownLibrary = library
        diverged
    }

    /**
     * Forgets the notebooks in [notebooks] that have nothing to save and returns the others, so that unsaved changes
     * kept after their screen closed do not hold the whole library in memory. [saveChanges] with the result does the same.
     */
    fun keepOnlyChanged(notebooks: List<Notebook>): List<Notebook> = synchronized(LOCK) {
        val clean = notebooks.filter { known[it.id]?.note == it }.mapTo(HashSet()) { it.id }
        clean.forEach { known.remove(it); redirects.remove(it) }
        notebooks.filterNot { it.id in clean }
    }

    private fun asCopy(note: Notebook, id: String, pageIds: Map<String, String>, copyTitle: (String) -> String): Pair<Notebook, Map<String, String>> {
        val ids = note.pages.associate { it.id to (pageIds[it.id] ?: UUID.randomUUID().toString()) }
        val copy = note.copy(id = id, title = copyTitle(note.title), updatedAt = System.currentTimeMillis(),
            pages = note.pages.map { it.copy(id = ids.getValue(it.id)) }, lastViewedPageId = note.lastViewedPageId?.let { ids[it] ?: it })
        return copy to ids
    }

    /**
     * Applies what changed from [base] to [mine] on top of [stored]. A folder field is applied only while the stored one
     * is still what [base] had, so a newer value is never overwritten.
     */
    private fun mergeLibrary(
        base: com.allient.folio.home.LibrarySettings, mine: com.allient.folio.home.LibrarySettings,
        stored: com.allient.folio.home.LibrarySettings, trashed: Set<String>,
    ): com.allient.folio.home.LibrarySettings {
        val before = base.folders.associateBy { it.id }
        val folders = LinkedHashMap(stored.folders.associateBy { it.id })
        mine.folders.forEach { folder ->
            val seen = before[folder.id]
            val now = folders[folder.id]
            if (folder == seen) return@forEach
            // Added here. One this instance saw and another has since removed stays removed.
            if (now == null) { if (seen == null) folders[folder.id] = folder }
            else if (seen != null) {
                fun <T> field(get: (com.allient.folio.home.NoteFolder) -> T): T = if (get(now) == get(seen)) get(folder) else get(now)
                folders[folder.id] = now.copy(name = field { it.name }, color = field { it.color }, style = field { it.style },
                    deletedAt = field { it.deletedAt }, parentId = field { it.parentId })
            }
        }
        val listed = mine.folders.mapTo(HashSet()) { it.id }
        base.folders.forEach { if (it.id !in listed && it.id in trashed && folders[it.id] == it) folders.remove(it.id) }
        return stored.copy(folders = folders.values.toList(),
            downloaded = stored.downloaded - (base.downloaded - mine.downloaded) + (mine.downloaded - base.downloaded))
    }

    /**
     * Whether two notebooks differ only in when and where they were last opened. Revisions count changes of everything
     * else, so opening a notebook, or writing it again only to store ids or a migrated shape, is not a conflict.
     */
    private fun sameContent(note: Notebook, other: Notebook) =
        note.copy(openedAt = other.openedAt, lastViewedPageId = other.lastViewedPageId) == other

    /**
     * [note] with the newer view fields: another instance may have opened it since this one saw it as [seen]. The latest
     * opening wins, and the stored page stays unless this instance moved.
     */
    private fun withStoredView(db: SQLiteDatabase, note: Notebook, seen: Notebook): Notebook =
        db.rawQuery("SELECT payload FROM notebooks WHERE id = ?", arrayOf(note.id)).use { row ->
            if (!row.moveToFirst()) return note
            val stored = JSONObject(row.getString(0))
            val page = stored.optString("lastViewedPageId", "").takeIf { id ->
                note.lastViewedPageId == seen.lastViewedPageId && note.pages.any { it.id == id }
            }
            note.copy(openedAt = maxOf(note.openedAt, stored.optLong("openedAt", 0)), lastViewedPageId = page ?: note.lastViewedPageId)
        }

    private fun requireUniqueIds(notebooks: List<Notebook>) {
        require(notebooks.map { it.id }.distinct().size == notebooks.size) { "Notebook IDs must be unique" }
    }

    private fun requireSameType(before: Notebook, note: Notebook) {
        require(before.infiniteCanvas == note.infiniteCanvas) { "Canvas type is fixed when a notebook is created" }
    }

    private fun ids(db: SQLiteDatabase, query: String, vararg arguments: String): List<String> =
        db.rawQuery(query, arguments).use { rows -> buildList { while (rows.moveToNext()) add(rows.getString(0)) } }

    private fun exists(db: SQLiteDatabase, notebookId: String) = ids(db, "SELECT id FROM notebooks WHERE id = ?", notebookId).isNotEmpty()

    private fun deleteLeftPages(db: SQLiteDatabase, note: Notebook) {
        val kept = note.pages.mapTo(HashSet()) { it.id }
        ids(db, "SELECT id FROM pages WHERE notebook_id = ?", note.id).filterNot { it in kept }.forEach { db.delete("pages", "id = ?", arrayOf(it)) }
    }

    /**
     * Writes one notebook's row and the pages that differ from [before]. A page id that another notebook holds gets a new
     * one, so that notebook keeps its page; returns true when that happened.
     */
    private fun writeRows(db: SQLiteDatabase, note: Notebook, before: Notebook?, seen: Notebook? = null): Boolean {
        require(!note.infiniteCanvas || (note.pages.size <= 1 && note.pages.all { it.template == "blank" || it.template.startsWith("inf-") })) { "Infinite canvases use one surface" }
        require(note.pages.map { it.id }.distinct().size == note.pages.size) { "Page IDs must be unique across notebooks" }
        val json = writeNote((if (seen == null) note else withStoredView(db, note, seen)).copy(pages = emptyList()))
        json.remove("pages")
        db.replaceOrThrow("notebooks", null, ContentValues().apply {
            put("id", note.id); put("title", note.title); put("updated_at", note.updatedAt); put("payload", json.toString())
        })
        // Include order so page moves also update correctly. The comparison is by identity for untouched pages
        // (data-class equals checks that first), so a stroke only serializes its own page.
        val saved = HashMap<String, Pair<Int, NotebookPage>>()
        before?.pages?.forEachIndexed { index, page -> saved[page.id] = index to page }
        // Another instance may have stored this page under another id (it had none, so each one made its own).
        val present = ids(db, "SELECT id FROM pages WHERE notebook_id = ?", note.id).toHashSet()
        var renamed = false
        note.pages.forEachIndexed { index, page ->
            val old = saved[page.id]
            if (old != null && old.first == index && old.second == page && page.id in present) return@forEachIndexed
            val taken = ids(db, "SELECT notebook_id FROM pages WHERE id = ?", page.id).any { it != note.id }
            val stored = if (taken) page.copy(id = UUID.randomUUID().toString()).also { renamed = true } else page
            // Straight to text: building a JSONObject per point ran large pages out of memory.
            val payload = PageJson.write(stored)
            db.replaceOrThrow("pages", null, ContentValues().apply {
                put("id", stored.id); put("notebook_id", note.id); put("position", index); put("payload", payload)
            })
        }
        return renamed
    }

    private fun revisionOf(notebookId: String): Long = revisions["${databaseFile.path}/$notebookId"] ?: 0

    private fun bump(notebookIds: Set<String>) = notebookIds.forEach { revisions["${databaseFile.path}/$it"] = ++lastRevision }

    @Synchronized
    fun loadLibrary(): com.allient.folio.home.LibrarySettings = readLibrary(helper.readableDatabase)

    private fun readLibrary(db: SQLiteDatabase): com.allient.folio.home.LibrarySettings {
        db.rawQuery("SELECT value FROM settings WHERE key = 'library'", null).use { rows ->
            if (!rows.moveToFirst()) return com.allient.folio.home.LibrarySettings()
            val json = JSONObject(rows.getString(0))
            val folders = json.optJSONArray("folders") ?: JSONArray()
            val downloads = json.optJSONArray("downloads") ?: JSONArray()
            return com.allient.folio.home.LibrarySettings(
                folders = List(folders.length()) { index -> folders.getJSONObject(index).let {
                    com.allient.folio.home.NoteFolder(it.getString("id"), it.getString("name"), it.optString("color", "sage"), it.optString("style", "classic"), it.optLong("deletedAt", 0).coerceAtLeast(0),
                        it.optString("parentId").takeIf { parent -> parent.isNotBlank() })
                } },
                downloaded = List(downloads.length()) { downloads.getString(it) }.toSet(),
            )
        }
    }

    private fun writeLibrary(db: SQLiteDatabase, settings: com.allient.folio.home.LibrarySettings) {
        db.replaceOrThrow("settings", null, ContentValues().apply {
            put("key", "library")
            put("value", JSONObject().put("folders", JSONArray().apply {
                settings.folders.forEach { put(folderJson(it)) }
            }).put("downloads", JSONArray(settings.downloaded.toList())).toString())
        })
    }

    @Synchronized
    fun close() = helper.close()

    /**
     * The library as it was at one moment, for a backup that runs next to the app: a private copy of the database is made
     * in [directory] and each notebook reads a page from it only when asked, keeping none. Close it to remove the copy.
     *
     * The live database is only read, one row per statement, so a save waits for one row at most and never for the backup.
     * `data_version` changes when anyone else commits; the copy then starts over, and after [COPY_ATTEMPTS] it fails.
     */
    @Synchronized
    fun openBackupSnapshot(directory: File, checkActive: () -> Unit = {}, onRowCopied: () -> Unit = {}): BackupSnapshot {
        migrateLegacy(helper.writableDatabase)
        check(directory.mkdirs()) { "Could not prepare the backup copy." }
        var copy: SQLiteDatabase? = null
        try {
            // Never the default error handler: on corruption it deletes the database files, attached ones included.
            val db = SQLiteDatabase.openDatabase(File(directory, "knotes.db").path, null,
                SQLiteDatabase.CREATE_IF_NECESSARY or SQLiteDatabase.NO_LOCALIZED_COLLATORS,
                DatabaseErrorHandler { throw SQLiteDatabaseCorruptException("Notebook database is damaged; original files preserved") })
            copy = db
            copyDatabase(db, checkActive, onRowCopied)
            return BackupSnapshot(db, directory, ImportedLibrary(snapshotNotebooks(db), readLibrary(db)))
        } catch (error: Throwable) {
            runCatching { copy?.close() }
            directory.deleteRecursively()
            throw error
        }
    }

    private fun copyDatabase(copy: SQLiteDatabase, checkActive: () -> Unit, onRowCopied: () -> Unit) {
        copy.execSQL("ATTACH DATABASE ? AS live", arrayOf(databaseFile.path))
        // The copy is thrown away after the backup, so it need not survive a crash.
        copy.execSQL("PRAGMA main.synchronous = OFF")
        val tables = mapOf(
            "settings" to "key TEXT PRIMARY KEY, value TEXT NOT NULL",
            "notebooks" to "id TEXT PRIMARY KEY, title TEXT NOT NULL, updated_at INTEGER NOT NULL, payload TEXT NOT NULL",
            "pages" to "id TEXT PRIMARY KEY, notebook_id TEXT NOT NULL, position INTEGER NOT NULL, payload TEXT NOT NULL",
        )
        tables.forEach { (table, columns) -> copy.execSQL("CREATE TABLE main.$table($columns)") }
        copy.execSQL("CREATE INDEX main.pages_notebook_position ON pages(notebook_id, position)")
        fun version(): Long = copy.rawQuery("PRAGMA live.data_version", null).use { check(it.moveToFirst()); it.getLong(0) }
        fun copiedUnchanged(start: Long): Boolean {
            tables.forEach { (table, columns) ->
                copy.execSQL("DELETE FROM main.$table")
                val names = columns.split(", ").joinToString { it.substringBefore(' ') }
                val rows = copy.rawQuery("SELECT rowid FROM live.$table ORDER BY rowid", null).use { ids ->
                    buildList { while (ids.moveToNext()) add(ids.getLong(0)) }
                }
                for (row in rows) {
                    checkActive()
                    // Inside SQLite, so a page of any size never reaches the Java heap.
                    copy.execSQL("INSERT INTO main.$table($names) SELECT $names FROM live.$table WHERE rowid = $row")
                    onRowCopied()
                    if (version() != start) return false
                }
            }
            return version() == start
        }
        var attempt = 1
        while (!copiedUnchanged(version())) {
            if (attempt == COPY_ATTEMPTS) throw java.io.IOException("Notes kept changing while the backup copied them. Folio tries again later.")
            Thread.sleep(300L * attempt++)
        }
        copy.execSQL("DETACH DATABASE live")
    }

    /** Notebooks in the order [load] gives them, with pages that are read from [db] on each access. */
    private fun snapshotNotebooks(db: SQLiteDatabase): List<Notebook> =
        db.query("notebooks", arrayOf("id", "payload"), null, null, null, null, "updated_at DESC").use { rows ->
            buildList {
                while (rows.moveToNext()) {
                    val json = JSONObject(rows.getString(1))
                    val pageRows = db.query("pages", arrayOf("id", "length(payload)"), "notebook_id = ?", arrayOf(rows.getString(0)), null, null, "position ASC").use { cursor ->
                        buildList { while (cursor.moveToNext()) add(cursor.getString(0) to cursor.getLong(1)) }
                    }
                    val pages = object : AbstractList<NotebookPage>() {
                        override val size get() = pageRows.size
                        // A page that cannot be read fails the whole backup; it is never left out.
                        override fun get(index: Int): NotebookPage = try {
                            val (id, length) = pageRows[index]
                            readPage(PageReader(db, id, length).use { readPageJson(it) }, json)
                        } catch (error: Exception) {
                            if (error is kotlin.coroutines.cancellation.CancellationException) throw error
                            throw IllegalStateException("Could not read your notebooks. No backup was created.", error)
                        }
                    }
                    // A canvas from before canvas version 1 is converted as it is read, which visits its pages over and over: read each once.
                    val oldCanvas = json.optBoolean("infiniteCanvas", false) && json.optInt("canvasVersion", 0) == 0
                    add(readNote(json, if (oldCanvas) pages.toList() else pages))
                }
            }
        }

    private fun migrateLegacy(db: SQLiteDatabase) {
        db.rawQuery("SELECT value FROM settings WHERE key = 'legacy_migrated'", null).use { if (it.moveToFirst()) return }
        val notes = try {
            val root = file.openRead().bufferedReader(Charsets.UTF_8).use { JSONObject(it.readText()) }
            require(root.has("notes")) { "Missing notes array in legacy storage" }
            root.objects("notes").map(::readNote)
        } catch (error: FileNotFoundException) {
            if (file.baseFile.exists() || File(file.baseFile.path + ".bak").exists()) throw error
            emptyList()
        }
        db.beginTransaction()
        try {
            notes.forEach { note ->
                val json = writeNote(note)
                val pages = json.getJSONArray("pages")
                json.remove("pages")
                db.insertOrThrow("notebooks", null, ContentValues().apply {
                    put("id", note.id); put("title", note.title); put("updated_at", note.updatedAt); put("payload", json.toString())
                })
                note.pages.forEachIndexed { index, page ->
                    db.insertOrThrow("pages", null, ContentValues().apply {
                        put("id", page.id); put("notebook_id", note.id); put("position", index); put("payload", pages.getJSONObject(index).toString())
                    })
                }
            }
            db.execSQL("INSERT INTO settings(key, value) VALUES('legacy_migrated', '1')")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private class Database(context: Context) : SQLiteOpenHelper(
        context, "knotes.db", null, 1,
        DatabaseErrorHandler { throw SQLiteDatabaseCorruptException("Notebook database is damaged; original files preserved") },
    ) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE notebooks(id TEXT PRIMARY KEY, title TEXT NOT NULL, updated_at INTEGER NOT NULL, payload TEXT NOT NULL)")
            db.execSQL("CREATE TABLE pages(id TEXT PRIMARY KEY, notebook_id TEXT NOT NULL, position INTEGER NOT NULL, payload TEXT NOT NULL)")
            db.execSQL("CREATE INDEX pages_notebook_position ON pages(notebook_id, position)")
            db.execSQL("CREATE TABLE settings(key TEXT PRIMARY KEY, value TEXT NOT NULL)")
        }
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            error("Unsupported notebook database upgrade: $oldVersion to $newVersion")
        }
    }

    fun serializeNotebook(note: Notebook): String = Companion.serializeNotebook(note)
    fun deserializeNotebook(json: String): Notebook = Companion.deserializeNotebook(json)

    companion object {
        private const val COPY_ATTEMPTS = 5

        /** Loads and writes of every instance take turns, so a read never mixes two writes. Guards the revisions. */
        private val LOCK = Any()
        /**
         * Which commit last changed the content of each notebook (see sameContent) or removed it, by database and id.
         * Every writer is in this process and no baseline outlives it, so nothing needs to be stored.
         */
        private val revisions = HashMap<String, Long>()
        private var lastRevision = 0L
        /** Matches no revision. */
        private const val STALE = -1L

        /** Metadata and vectors only; portable archives must bundle image/attachment files separately. */
        fun serializeNotebook(note: Notebook): String = writeNote(note).put("version", 2).toString()

        /** Feeds [digest] the same bytes as `serializeNotebook(note)`, one page at a time (see [writeNotebookJson]). */
        fun digestNotebook(digest: java.security.MessageDigest, note: Notebook) =
            writeNotebookJson(note, { digest.update(it.toByteArray(Charsets.UTF_8)) })

        /**
         * Hands [emit] the text of `serializeNotebook(note)` in pieces: the note's own fields, then one page at a time.
         * Building the whole of a heavy notebook as JSON objects and one string ran the app out of memory.
         */
        fun writeNotebookJson(note: Notebook, emit: (String) -> Unit, page: (NotebookPage) -> String = PageJson::write) {
            val shell = writeNote(note.copy(pages = emptyList())).toString()
            check(shell.endsWith("\"pages\":[]}")) { "pages must be the last key" }
            emit(shell.dropLast(2))
            note.pages.forEachIndexed { index, item -> if (index > 0) emit(","); emit(page(item)) }
            emit("],\"version\":2}")
        }

        /**
         * Reads notebook JSON of any size one page at a time, and hands each page to [onPage] without keeping it.
         * [open] is called twice: first for the note's own fields (coordinates depend on "infiniteCanvas", wherever that
         * key sits), then for the pages. [visit] sees every object before it is read (to check and rewrite file paths).
         * The note's fields together may take [metadataChars] and each page [pageChars]. Returns the note without pages.
         */
        fun readNotebookStream(open: () -> java.io.Reader, metadataChars: Long, pageChars: Long, visit: (JSONObject) -> Unit, onPage: (NotebookPage) -> Unit): Notebook =
            readNote(readPages(open, metadataChars, pageChars, visit, onPage), emptyList())

        private fun readPages(open: () -> java.io.Reader, metadataChars: Long, pageChars: Long, visit: (JSONObject) -> Unit, onPage: (NotebookPage) -> Unit): JSONObject {
            val metadata = JSONObject()
            var pagesSeen = false
            BudgetReader(open(), metadataChars).use { input ->
                val reader = android.util.JsonReader(input).apply { isLenient = true }
                reader.beginObject()
                while (reader.hasNext()) {
                    val key = reader.nextName()
                    if (key == "pages") {
                        require(!pagesSeen && reader.peek() == android.util.JsonToken.BEGIN_ARRAY) { "Invalid Folio note: pages" }
                        pagesSeen = true
                        val left = input.remaining
                        input.remaining = Long.MAX_VALUE
                        reader.skipValue()
                        input.remaining = left
                    } else metadata.put(key, readJsonValue(reader, -1))
                }
                reader.endObject()
                // Read to the end, so a cut or oversized stream is noticed.
                input.remaining = Long.MAX_VALUE
                input.drain()
            }
            require(pagesSeen) { "Invalid Folio note: missing pages" }
            visit(metadata)
            BudgetReader(open(), Long.MAX_VALUE).use { input ->
                val reader = android.util.JsonReader(input).apply { isLenient = true }
                reader.beginObject()
                while (reader.hasNext()) {
                    if (reader.nextName() != "pages") { reader.skipValue(); continue }
                    reader.beginArray()
                    while (true) {
                        input.remaining = pageChars
                        if (!reader.hasNext()) break
                        val page = readPageJson(reader, strict = true)
                        visit(page)
                        onPage(readPage(page, metadata))
                    }
                    input.remaining = Long.MAX_VALUE
                    reader.endArray()
                }
            }
            return metadata
        }

        /** [readNotebookStream] keeping the pages: what `deserializeNotebook` returns for the same text. */
        fun readNotebook(open: () -> java.io.Reader, metadataChars: Long, pageChars: Long, visit: (JSONObject) -> Unit): Notebook {
            val pages = mutableListOf<NotebookPage>()
            val metadata = readPages(open, metadataChars, pageChars, visit, pages::add)
            return readNote(metadata, pages)
        }

        /** Fails when more than [remaining] characters are read, so hostile data can't grow without bound. Skips a byte order mark. */
        internal class BudgetReader(private val source: java.io.Reader, var remaining: Long) : java.io.Reader() {
            private var start = true
            override fun read(buffer: CharArray, offset: Int, length: Int): Int {
                var count = source.read(buffer, offset, length)
                if (start && count > 0) {
                    start = false
                    if (buffer[offset] == '\uFEFF') {
                        System.arraycopy(buffer, offset + 1, buffer, offset, count - 1)
                        count--
                        if (count == 0) return read(buffer, offset, length)
                    }
                }
                if (count > 0) {
                    if (remaining != Long.MAX_VALUE) remaining -= count
                    requireUser(remaining >= 0, R.string.error_backup_data_too_large) { "Notebook data exceeds the size limit." }
                }
                return count
            }
            fun drain() { val buffer = CharArray(8192); while (read(buffer, 0, buffer.size) >= 0) Unit }
            override fun close() = source.close()
        }
        fun deserializeNotebook(json: String): Notebook {
            val root = JSONObject(json)
            require(root.has("pages") && root.get("pages") is JSONArray) { "Invalid Folio note: missing pages" }
            return readNote(root)
        }

    private fun readPoints(stroke: JSONObject, note: JSONObject): List<InkPoint> {
        val compact = stroke.opt("points") as? PointArrays
            ?: return stroke.objects("points").map { point -> InkPoint(point.coordinate("x", note), point.coordinate("y", note), point.unit("pressure"), point.optLong("elapsedMillis", 0).coerceIn(0L, 86_400_000L)) }
        // Same rules as the JSONObject path above: missing or non-finite values fall back to 0, then the same ranges.
        val infinite = note.optBoolean("infiniteCanvas", false)
        fun coordinate(value: Double) = finite(if (value.isNaN()) 0f else value.toFloat()).let { if (infinite) it.coerceIn(-100000f, 100000f) else it.coerceIn(0f, 1f) }
        return List(compact.size) { i ->
            InkPoint(coordinate(compact.x[i]), coordinate(compact.y[i]),
                finite(if (compact.pressure[i].isNaN()) 0f else compact.pressure[i].toFloat()).coerceIn(0f, 1f),
                compact.elapsed[i].coerceIn(0L, 86_400_000L))
        }
    }

    /**
     * A text's font files that can still be used: existing files inside an app media folder ("files/media"). A missing
     * file (deleted, or a damaged backup) is left out, so the text falls back to its built-in font and export still works.
     */
    private fun fontFiles(text: JSONObject): List<String> {
        val fonts = text.optJSONArray("fonts") ?: return emptyList()
        return (0 until fonts.length()).mapNotNull { index ->
            fonts.optJSONObject(index)?.optString("path", "")?.takeIf { path ->
                path.isNotBlank() && runCatching { File(path).let { it.isFile && it.canonicalPath.contains("${File.separator}files${File.separator}media${File.separator}") } }.getOrDefault(false)
            }
        }.distinct()
    }

    /** True when the page or one of its layers, strokes, texts, images or blocks has no stored id (readPage makes one up). */
    private fun lacksIds(page: JSONObject): Boolean {
        fun missing(item: JSONObject) = item.optString("id", "").isBlank()
        if (missing(page)) return true
        return listOf("layers", "strokes", "texts", "images", "blocks").any { key ->
            val items = page.optJSONArray(key) ?: return@any false
            (0 until items.length()).any { items.optJSONObject(it)?.let(::missing) ?: false }
        }
    }

    /** A stroke's points read straight from the stream: four primitives per point instead of a JSONObject and boxed numbers. */
    private class PointArrays(val size: Int, val x: DoubleArray, val y: DoubleArray, val pressure: DoubleArray, val elapsed: LongArray)

    /**
     * Reads one page like JSONObject(text) would, except that each stroke's "points" become [PointArrays]. Values
     * keep JSONObject's types (Integer, Long or Double for numbers, NULL for null) so every other field reads the same.
     */
    private fun readPageJson(input: java.io.Reader): JSONObject =
        // Like JSONObject(String), anything after the page's closing brace is ignored.
        readPageJson(android.util.JsonReader(input).apply { isLenient = true }, strict = false)

    /** With [strict] (imports), a point that is not an object is an error, as it is for `deserializeNotebook`. */
    private fun readPageJson(reader: android.util.JsonReader, strict: Boolean): JSONObject = readJsonObject(reader, 0, strict)

    private fun readPointArrays(reader: android.util.JsonReader, strict: Boolean): PointArrays {
        var size = 0
        var x = DoubleArray(64); var y = DoubleArray(64); var pressure = DoubleArray(64); var elapsed = LongArray(64)
        reader.beginArray()
        while (reader.hasNext()) {
            if (size == x.size) { val n = size * 2; x = x.copyOf(n); y = y.copyOf(n); pressure = pressure.copyOf(n); elapsed = elapsed.copyOf(n) }
            var px = Double.NaN; var py = Double.NaN; var pp = Double.NaN; var pt = 0L
            if (reader.peek() != android.util.JsonToken.BEGIN_OBJECT) {
                if (strict) throw org.json.JSONException("Invalid stroke point")
                reader.skipValue(); continue
            }
            reader.beginObject()
            while (reader.hasNext()) {
                val key = reader.nextName()
                // Numbers are read directly; a quoted number (never written by Folio) still converts like org.json does.
                val number = when (reader.peek()) {
                    android.util.JsonToken.NUMBER -> reader.nextDouble()
                    android.util.JsonToken.STRING -> reader.nextString().trim().toDoubleOrNull() ?: Double.NaN
                    else -> { reader.skipValue(); Double.NaN }
                }
                when (key) {
                    "x" -> px = number
                    "y" -> py = number
                    "pressure" -> pp = number
                    "elapsedMillis" -> pt = if (number.isFinite()) number.toLong() else 0L
                }
            }
            reader.endObject()
            x[size] = px; y[size] = py; pressure[size] = pp; elapsed[size] = pt; size++
        }
        reader.endArray()
        return PointArrays(size, x, y, pressure, elapsed)
    }

    // depth 0 = the page, 1 = an element of its "strokes" array, -1 = anything else.
    private fun readJsonObject(reader: android.util.JsonReader, depth: Int, strict: Boolean = false): JSONObject {
        val result = JSONObject()
        reader.beginObject()
        while (reader.hasNext()) {
            val key = reader.nextName()
            when {
                depth == 1 && key == "points" && reader.peek() == android.util.JsonToken.BEGIN_ARRAY -> result.put(key, readPointArrays(reader, strict))
                depth == 0 && key == "strokes" && reader.peek() == android.util.JsonToken.BEGIN_ARRAY -> {
                    val strokes = JSONArray()
                    reader.beginArray()
                    while (reader.hasNext()) strokes.put(if (reader.peek() == android.util.JsonToken.BEGIN_OBJECT) readJsonObject(reader, 1, strict) else readJsonValue(reader, -1))
                    reader.endArray()
                    result.put(key, strokes)
                }
                else -> result.put(key, readJsonValue(reader, -1))
            }
        }
        reader.endObject()
        return result
    }

    internal fun readJsonValue(reader: android.util.JsonReader, depth: Int): Any {
        fun number(text: String): Any = if (text.any { it == '.' || it == 'e' || it == 'E' }) text.toDouble()
            else text.toLongOrNull()?.let { if (it in Int.MIN_VALUE..Int.MAX_VALUE) it.toInt() else it } ?: text.toDouble()
        return when (reader.peek()) {
            android.util.JsonToken.BEGIN_OBJECT -> readJsonObject(reader, depth)
            android.util.JsonToken.BEGIN_ARRAY -> JSONArray().also { array -> reader.beginArray(); while (reader.hasNext()) array.put(readJsonValue(reader, -1)); reader.endArray() }
            android.util.JsonToken.STRING -> reader.nextString()
            android.util.JsonToken.NUMBER -> number(reader.nextString())
            android.util.JsonToken.BOOLEAN -> reader.nextBoolean()
            android.util.JsonToken.NULL -> { reader.nextNull(); JSONObject.NULL }
            else -> throw org.json.JSONException("Unexpected JSON in notebook page: ${reader.peek()}")
        }
    }

    private fun readPage(page: JSONObject, note: JSONObject): NotebookPage {
        val layers = page.objects("layers").map { layer ->
            InkLayer(layer.id(), layer.optString("name", "Layer"), layer.optBoolean("visible", true), layer.optBoolean("locked", false))
        }.ifEmpty { listOf(InkLayer(id = "ink", name = "Layer 1")) }
        // Older notes have implicit "ink" layers. Preserve orphaned content rather than hiding it.
        val strokes = page.objects("strokes").map { stroke ->
            InkStroke(
                brush = stroke.optString("brush", "Pen"),
                color = stroke.optInt("color", 0xFF252525.toInt()),
                width = stroke.number("width", 3f, .01f, 256f),
                points = readPoints(stroke, note),
                id = stroke.id(), layerId = stroke.layer(), tags = stroke.strings("tags"), filled = stroke.optBoolean("filled", false), engine = stroke.optString("engine", "legacy"), lineStyle = stroke.optString("lineStyle", "solid"),
                fillColor = if (stroke.has("fillColor") && !stroke.isNull("fillColor")) stroke.getInt("fillColor") else null,
                texture = stroke.number("texture", .65f, 0f, 1f), grain = stroke.number("grain", 1f, .4f, 4f),
                angle = stroke.number("angle", 0f, -180f, 180f), variant = stroke.optString("variant", ""),
            )
        }
        val texts = page.objects("texts").map { text ->
            InkText(text.id(), text.optString("text", ""), text.coordinate("x", note, .15f), text.coordinate("y", note, .15f),
                text.number("size", 22f, 1f, 512f), text.optInt("color", 0xFF252525.toInt()), text.layer(),
                text.optString("font", "Sans"), text.optBoolean("bold", false), text.optBoolean("italic", false),
                text.optBoolean("underline", false), text.optString("alignment", "Start"), text.number("lineSpacing", 1f, .6f, 2.5f),
                text.optString("kind", "plain"), text.optString("target", ""), text.number("boxWidth", .32f, .08f, 1f),
                text.number("rotation", 0f, -360f, 360f), text.optBoolean("flipX", false), text.optBoolean("flipY", false), text.number("z", 3f, -1e6f, 1e6f),
                fontFiles(text))
        }
        val images = page.objects("images").map { image ->
            InkImage(image.id(), image.optString("path", ""), image.coordinate("x", note, .1f), image.coordinate("y", note, .1f),
                image.number("width", .6f, .001f, 1f), image.number("height", .4f, .001f, 1f), image.layer(),
                image.number("rotation", 0f, -360f, 360f), image.optBoolean("flipX", false), image.optBoolean("flipY", false), image.number("z", 0f, -1e6f, 1e6f))
        }
        val blocks = page.objects("blocks").map { block ->
            fun fractions(key: String) = block.optJSONArray(key)?.let { a -> (0 until a.length()).map { a.optDouble(it, 0.0).toFloat().coerceIn(.001f, 1f) } }.orEmpty()
            InkBlock(block.id(), block.optString("kind", InkBlock.Table), block.coordinate("x", note, .2f), block.coordinate("y", note, .2f),
                block.number("width", .5f, .01f, 4f), block.number("height", .3f, .01f, 4f), block.layer(), block.optInt("fill", 0),
                block.optString("text", ""), block.number("textSize", 16f, 6f, 96f), fractions("rows"), fractions("columns"),
                block.optBoolean("headerRow", true), block.optBoolean("headerColumn", true), block.number("borderWidth", 3f, 0f, 16f),
                block.optInt("borderColor", 0xFF8E8E93.toInt()), block.optInt("headerFill", 0xFFC0C0C3.toInt()),
                block.optJSONArray("merges")?.let { a -> (0 until a.length()).mapNotNull { i -> a.optJSONArray(i)?.takeIf { it.length() == 4 }?.let { m -> List(4) { k -> m.optInt(k) } } } }.orEmpty(),
                block.number("z", 1f, -1e6f, 1e6f), block.optInt("textColor", 0), block.optString("review", "").take(200), block.optBoolean("code", false))
        }
        val referencedLayers = (strokes.map { it.layerId } + texts.map { it.layerId } + images.map { it.layerId } + blocks.map { it.layerId }).distinct()
        val recoveredLayers = referencedLayers.filter { id -> layers.none { it.id == id } }.map { InkLayer(id = it, name = "Recovered layer") }
        return NotebookPage(page.id(), strokes, page.optString("template", "blank"), layers + recoveredLayers, texts, images, page.optString("outline", ""), blocks,
            PagePaper.stored(page.optString("paperColor", "")))
    }

    /** [pages], when given, were already read one by one (see load); otherwise they come from the note's "pages". */
    private fun readNote(note: JSONObject, pages: List<NotebookPage>? = null): Notebook = Notebook(
        id = note.id(),
        title = note.optString("title", "Untitled note"),
        updatedAt = note.optLong("updatedAt", System.currentTimeMillis()).coerceAtLeast(0),
        pages = (pages ?: note.objects("pages").map { page -> readPage(page, note) }).ifEmpty { listOf(NotebookPage()) },
        folderId = note.optString("folderId", "").ifBlank { null },
        favorite = note.optBoolean("favorite", false),
        openedAt = note.optLong("openedAt", 0),
        lastViewedPageId = note.optString("lastViewedPageId", "").ifBlank { null },
        infiniteCanvas = note.optBoolean("infiniteCanvas", false),
        canvasVersion = note.optInt("canvasVersion", 0),
        createdAt = note.optLong("createdAt", 0).takeIf { it > 0 } ?: note.optLong("updatedAt", System.currentTimeMillis()).coerceAtLeast(0),
        deletedAt = note.optLong("deletedAt", 0).coerceAtLeast(0),
        pageAspect = note.optDouble("pageAspect", 0.0).toFloat().takeIf { it in WIDE_PAGE_ASPECT_RANGE } ?: 0f,
        pins = note.objects("pins").map { CanvasPin(it.id(), it.optString("name", "Pin"), it.number("x", .5f, -100000f, 100000f), it.number("y", .5f, -100000f, 100000f), it.number("zoom", 1f, .1f, 5f)) },
        tags = note.strings("tags"),
        attachments = note.objects("attachments").map {
            NoteAttachment(it.id(), it.optString("name", "Attachment"), it.optString("path", ""), it.optString("mimeType", "application/octet-stream"),
                inkTimes = it.optJSONObject("inkTimes")?.let { times ->
                    times.keys().asSequence().associateWith { id -> times.optLong(id).coerceAtLeast(0) }
                }.orEmpty())
        },
    ).let { if (it.infiniteCanvas && it.canvasVersion == 0) migrateInfiniteCanvas(it) else it }

    private fun writeNote(note: Notebook): JSONObject = JSONObject()
        .put("id", note.id).put("title", note.title).put("updatedAt", note.updatedAt)
        .put("lastViewedPageId", note.lastViewedPageId ?: "")
        .put("infiniteCanvas", note.infiniteCanvas)
        .put("canvasVersion", note.canvasVersion)
        .put("createdAt", note.createdAt).put("deletedAt", note.deletedAt)
        .apply { note.widePageAspect?.let { put("pageAspect", it.toDouble()) } }
        .put("pins", array(note.pins.map { JSONObject().put("id", it.id).put("name", it.name).put("x", it.x).put("y", it.y).put("zoom", it.zoom) }))
        .put("folderId", note.folderId ?: "").put("favorite", note.favorite).put("openedAt", note.openedAt)
        .put("tags", array(note.tags)).put("attachments", array(note.attachments.map {
            JSONObject().put("id", it.id).put("name", it.name).put("path", it.path).put("mimeType", it.mimeType)
                .apply { if (it.inkTimes.isNotEmpty()) put("inkTimes", JSONObject().also { times -> it.inkTimes.forEach { (id, at) -> times.put(id, at) } }) }
        })).put("pages", array(note.pages.map { page ->
            JSONObject().put("id", page.id).put("template", page.template).put("outline", page.outline)
                .put("layers", array(page.layers.map { layer ->
                    JSONObject().put("id", layer.id).put("name", layer.name).put("visible", layer.visible).put("locked", layer.locked)
                })).put("strokes", array(page.strokes.map { stroke ->
                    JSONObject().put("id", stroke.id).put("layerId", stroke.layerId).put("tags", array(stroke.tags))
                        .put("texture", stroke.texture).put("grain", stroke.grain).put("angle", stroke.angle).put("variant", stroke.variant)
                        .put("engine", stroke.engine).put("filled", stroke.filled).put("fillColor", stroke.fillColor ?: JSONObject.NULL).put("lineStyle", stroke.lineStyle).put("brush", stroke.brush).put("color", stroke.color).put("width", finite(stroke.width, 3f).toDouble())
                        .put("points", array(stroke.points.map { point ->
                            JSONObject().put("x", compact(point.x)).put("y", compact(point.y)).put("pressure", compact(point.pressure)).put("elapsedMillis", point.elapsedMillis)
                        }))
                })).put("texts", array(page.texts.map { text ->
                    JSONObject().put("id", text.id).put("text", text.text).put("x", finite(text.x).toDouble()).put("y", finite(text.y).toDouble())
                        .put("size", finite(text.size, 22f).toDouble()).put("color", text.color).put("layerId", text.layerId)
                        .put("font", text.font).put("bold", text.bold).put("italic", text.italic).put("underline", text.underline)
                        .put("alignment", text.alignment).put("lineSpacing", finite(text.lineSpacing, 1f).toDouble())
                        .put("kind", text.kind).put("target", text.target).put("boxWidth", finite(text.boxWidth, .32f).toDouble())
                        .put("rotation", finite(text.rotation).toDouble()).put("flipX", text.flipX).put("flipY", text.flipY).put("z", finite(text.z, 3f).toDouble())
                        // "path" keys are what .folio export bundles and import maps to the restored copy.
                        .apply { if (text.fontFiles.isNotEmpty()) put("fonts", array(text.fontFiles.map { JSONObject().put("path", it) })) }
                })).put("images", array(page.images.map { image ->
                    JSONObject().put("id", image.id).put("path", image.path).put("x", finite(image.x).toDouble()).put("y", finite(image.y).toDouble())
                        .put("width", finite(image.width, .6f).toDouble()).put("height", finite(image.height, .4f).toDouble()).put("layerId", image.layerId)
                        .put("rotation", finite(image.rotation).toDouble()).put("flipX", image.flipX).put("flipY", image.flipY).put("z", finite(image.z).toDouble())
                })).put("blocks", array(page.blocks.map { block ->
                    JSONObject().put("id", block.id).put("kind", block.kind).put("x", finite(block.x).toDouble()).put("y", finite(block.y).toDouble())
                        .put("width", finite(block.width, .5f).toDouble()).put("height", finite(block.height, .3f).toDouble()).put("layerId", block.layerId)
                        .put("fill", block.fill).put("text", block.text).put("textSize", finite(block.textSize, 16f).toDouble())
                        .put("rows", array(block.rows.map { finite(it, 1f).toDouble() })).put("columns", array(block.columns.map { finite(it, 1f).toDouble() }))
                        .put("headerRow", block.headerRow).put("headerColumn", block.headerColumn).put("borderWidth", finite(block.borderWidth, 3f).toDouble())
                        .put("borderColor", block.borderColor).put("headerFill", block.headerFill).put("z", finite(block.z, 1f).toDouble())
                        .put("merges", array(block.merges.map { array(it) }))
                        .apply { if (block.textColor != 0) put("textColor", block.textColor) }
                        .apply { if (block.review.isNotEmpty()) put("review", block.review) }
                        .apply { if (block.code) put("code", true) }
                })).apply { PagePaper.stored(page.paperColor).let { if (it.isNotEmpty()) put("paperColor", it) } }
        }))

    private fun JSONObject.id() = optString("id", "").ifBlank { UUID.randomUUID().toString() }
    private fun JSONObject.layer() = optString("layerId", "ink").ifBlank { "ink" }
    private fun JSONObject.unit(key: String, default: Float = 0f) = number(key, default, 0f, 1f)
    private fun JSONObject.coordinate(key: String, note: JSONObject, default: Float = 0f) =
        if (note.optBoolean("infiniteCanvas", false)) number(key, default, -100000f, 100000f) else unit(key, default)
    private fun JSONObject.number(key: String, default: Float, min: Float, max: Float): Float =
        finite(optDouble(key, default.toDouble()).toFloat(), default).coerceIn(min, max)
    private fun finite(value: Float, default: Float = 0f) = if (value.isFinite()) value else default
    /**
     * Stroke points rounded to 5 decimals (far below a pixel). A Float widened to Double prints
     * 17 digits, which made pages ~2x larger and forced org.json onto its slow BigInteger parse path.
     */
    private fun compact(value: Float): Double {
        val number = finite(value).toDouble()
        return if (kotlin.math.abs(number) < 1e9) Math.round(number * 100_000.0) / 100_000.0 else number
    }
    private fun JSONObject.objects(key: String): List<JSONObject> {
        if (!has(key)) return emptyList()
        val items = getJSONArray(key)
        return List(items.length()) { items.getJSONObject(it) }
    }
    private fun JSONObject.strings(key: String): List<String> {
        if (!has(key)) return emptyList()
        val items = getJSONArray(key)
        return List(items.length()) { items.getString(it) }.filter { it.isNotBlank() }.distinct()
    }
    private fun array(items: List<*>): JSONArray = JSONArray().apply { items.forEach { put(it) } }
}
}

/** Shared by SQLite, library backups and the backup signature. deletedAt is written only for folders in Trash, parentId only for folders inside another folder. */
internal fun folderJson(folder: com.allient.folio.home.NoteFolder): JSONObject = JSONObject().put("id", folder.id).put("name", folder.name)
    .put("color", folder.color).put("style", folder.style).apply { if (folder.deletedAt > 0) put("deletedAt", folder.deletedAt); folder.parentId?.let { put("parentId", it) } }

internal fun serializeNotebook(note: Notebook): String = NotebookStorage.serializeNotebook(note)
internal fun deserializeNotebook(json: String): Notebook = NotebookStorage.deserializeNotebook(json)
