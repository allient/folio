package com.allient.folio

import com.allient.folio.home.LibrarySettings
import java.io.File
import java.lang.ref.WeakReference
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The library on the main thread, as folder sync reaches it. Everything here is called on that thread, except [change] itself. */
internal class SyncHost(
    val notes: () -> Pair<List<Notebook>, LibrarySettings>?,
    /** [NotebookViewModel.changeForSync]. */
    val change: ((List<Notebook>, LibrarySettings) -> Pair<List<Notebook>, LibrarySettings>?, (Boolean) -> Unit) -> Unit,
    /** Whether a note may be replaced now: it is not open, being recorded into, or behind another screen. */
    val free: (id: String) -> Boolean,
    val post: (() -> Unit) -> Unit,
)

/** Digests worked out since the app started. The notes are held weakly, so an old version of one can go. */
internal class SyncDigests {
    class Known(val note: WeakReference<Notebook>, val body: String, val exact: Boolean)
    val known = ConcurrentHashMap<String, Known>()
}

/** Folder sync's view of the notebooks. Blocking, on a worker; one pass uses one of these. */
internal class SyncNotebooks(
    private val host: SyncHost, private val memory: SyncDatabase, private val files: NotebookFiles, private val digests: SyncDigests,
    private val copyTitle: (String) -> String, private val checkActive: () -> Unit,
) : SyncLibrary {
    /** The library is not loaded, or could not be: the pass ends. */
    class NotReady : Exception("Folder sync: the library is not ready")

    lateinit var archives: SyncArchives
    private var byId = emptyMap<String, Notebook>()
    private var settings = LibrarySettings()

    override fun notes(): Map<String, Boolean> {
        refresh()
        return byId.mapValues { it.value.deletedAt > 0 }
    }

    private fun refresh() {
        var now: Pair<List<Notebook>, LibrarySettings>? = null
        onMain { done -> host.post { now = host.notes(); done(true) } }
        val (all, library) = now ?: throw NotReady()
        byId = all.associateBy { it.id }
        settings = library
    }

    /** Starts [work] and waits for its answer, unless the pass is stopped: what it did by then is settled by the next one. */
    private fun onMain(work: (done: (Boolean) -> Unit) -> Unit): Boolean {
        val latch = CountDownLatch(1)
        var result = false
        work { result = it; latch.countDown() }
        while (!latch.await(200, TimeUnit.MILLISECONDS)) checkActive()
        return result
    }

    fun note(id: String): Notebook = byId[id] ?: throw SyncBusy()
    fun place(note: Notebook) = SyncPlace(note.title, SyncNotes.folders(settings, note.folderId), note.favorite, note.updatedAt)
    override fun title(id: String) = byId[id]?.title ?: id
    override fun state(id: String): SyncState = note(id).let { SyncState(body(it, exact = false), meta(it, settings)) }

    private fun meta(note: Notebook, library: LibrarySettings) = SyncNotes.meta(note.title, SyncNotes.folders(library, note.folderId), note.favorite)

    /** The digest of what is written in [note]; [exact] does not trust the quick mark kept from an earlier start. */
    private fun body(note: Notebook, exact: Boolean): String {
        digests.known[note.id]?.let { known ->
            val before = known.note.get()
            if (before != null && SyncNotes.sameInstance(before, note) && (known.exact || !exact)) return known.body
        }
        val stamp = SyncNotes.stamp(note, checkActive)
        val kept = if (exact) null else memory.digest(note.id, stamp)
        val body = kept ?: digest(note).also { memory.putDigest(note.id, stamp, it) }
        digests.known[note.id] = SyncDigests.Known(WeakReference(note), body, kept == null)
        return body
    }

    private fun digest(note: Notebook): String {
        val digest = MessageDigest.getInstance("SHA-256")
        SyncNotes.body(note, { path -> File(path).let { if (it.isFile) mediaHash(it) else "missing" } }, checkActive) { digest.update(it.toByteArray(Charsets.UTF_8)) }
        return digest.digest().hex()
    }

    /** The digest of a media file. They never change once written, so it is worked out once. */
    fun mediaHash(file: File): String = memory.mediaHash(file) ?: run {
        val digest = MessageDigest.getInstance("SHA-256")
        CheckedInput(file.inputStream(), checkActive).use { input -> val buffer = ByteArray(64 * 1024); while (true) { val count = input.read(buffer); if (count < 0) break; digest.update(buffer, 0, count) } }
        digest.digest().hex().also { memory.putMedia(file, it) }
    }

    private fun ByteArray.hex() = joinToString("") { "%02x".format(java.util.Locale.ROOT, it) }

    /** Reads the note in [file] and hands it to [use]; its new media go again unless [use] says the library has them now. */
    private fun <T> incoming(id: String, file: SyncFile, header: SyncHeader, before: Notebook?, use: (Notebook, kept: () -> Unit) -> T): T {
        val staging = files.newMediaFolder()
        var kept = false
        try {
            val note = archives.read(file, staging) { hash -> if (hash.length == 64) memory.media(hash) else null }
            if (!SyncNotes.isUsable(note, id, before)) throw SyncFileProblem(SyncProblem.Damaged)
            return use(note.copy(updatedAt = header.place.updatedAt.takeIf { it > 0 } ?: note.updatedAt, openedAt = 0, lastViewedPageId = null, deletedAt = 0)) { kept = true }
        } finally { if (!kept) staging.deleteRecursively() }
    }

    /**
     * Saves [change] if the note [id] still is what this pass saw ([expected]; null: there is none). [applied] is called once the
     * library has the change, even when it could not be saved yet.
     */
    private fun save(id: String, expected: Notebook?, applied: () -> Unit = {}, change: (Notebook?, List<Notebook>, LibrarySettings) -> Pair<List<Notebook>, LibrarySettings>) {
        val seen = settings
        val stored = onMain { done -> host.change({ all, library ->
            val now = all.firstOrNull { it.id == id }
            val same = if (expected == null) now == null else now != null && now.deletedAt == 0L && SyncNotes.sameInstance(now, expected) && meta(now, library) == meta(expected, seen)
            if (!same || !host.free(id)) null else change(now, all, library).also { applied() }
        }, done) }
        if (!stored) throw SyncBusy()
        refresh()
    }

    /** [expected], checked against every word of the note: it is about to be replaced. */
    private fun checked(id: String, expected: SyncState): Notebook = note(id).also { if (body(it, exact = true) != expected.body || meta(it, settings) != expected.meta) throw SyncBusy() }

    private fun Notebook.at(place: SyncPlace, folder: String?) = copy(title = place.title, folderId = folder, favorite = place.favorite)

    override fun take(id: String, file: SyncFile, header: SyncHeader, expected: SyncState?, keepPlace: Boolean, keepOldAs: String?, before: (SyncState) -> Unit): SyncLibrary.Taken {
        val current = expected?.let { checked(id, it) }
        if (!mayReplace(id)) throw SyncBusy()
        return incoming(id, file, header, current) { read, kept ->
            val place = if (keepPlace) place(current!!) else header.place
            val state = SyncState(digest(read), SyncNotes.meta(place.title, place.folders, place.favorite))
            val old = keepOldAs?.let { SyncNotes.copy(current!!, it, copyTitle(current.title)) }
            before(state)
            save(id, current, kept) { now, all, library ->
                val (made, folder) = SyncNotes.folder(library, place.folders)
                val new = read.at(place, folder).copy(openedAt = now?.openedAt ?: 0, lastViewedPageId = now?.lastViewedPageId?.takeIf { page -> read.pages.any { it.id == page } })
                val rest = if (now == null) listOf(new) + all else all.map { if (it.id == id) new else it }
                (if (old == null || rest.any { it.id == old.id }) rest else rest + old.copy(folderId = now!!.folderId, favorite = false)) to made
            }
            SyncLibrary.Taken(state, old?.let { note -> byId[note.id]?.let { SyncState(body(it, exact = false), meta(it, settings)) } })
        }
    }

    /** Asked before the file is read, which takes long; [save] asks again. */
    private fun mayReplace(id: String) = onMain { done -> host.post { done(host.free(id)) } }

    override fun takePlace(id: String, header: SyncHeader, expected: SyncState, before: (SyncState) -> Unit): SyncState {
        val current = note(id)
        if (!mayReplace(id)) throw SyncBusy()
        val place = header.place
        val state = SyncState(expected.body, SyncNotes.meta(place.title, place.folders, place.favorite))
        before(state)
        save(id, current) { _, all, library ->
            val (made, folder) = SyncNotes.folder(library, place.folders)
            all.map { if (it.id == id) it.at(place, folder) else it } to made
        }
        return state
    }

    override fun addCopy(copyId: String, file: SyncFile, header: SyncHeader): SyncState = incoming(header.noteId, file, header, null) { read, kept ->
        val copy = SyncNotes.copy(read, copyId, copyTitle(header.place.title))
        save(copyId, null, kept) { _, all, library ->
            val (made, folder) = SyncNotes.folder(library, header.place.folders)
            (listOf(copy.copy(folderId = folder)) + all) to made
        }
        state(copyId)
    }
}
