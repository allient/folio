package com.allient.folio

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Base64
import com.allient.folio.home.LibrarySettings
import com.allient.folio.home.NoteFolder
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipInputStream
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

/** Where synced files are kept: a folder the user chose, which another app may carry to their other devices. */
internal interface SyncFolder {
    /** File name to what [open] and [delete] take. */
    fun list(): Map<String, String>
    fun open(id: String): InputStream
    /** The file appears under [name] only once it is complete, where the folder allows renaming. Returns what [open] takes. */
    fun write(name: String, content: File, checkActive: () -> Unit = {}): String
    fun delete(id: String)
}

internal class DirectorySyncFolder(private val directory: File) : SyncFolder {
    override fun list() = directory.listFiles().orEmpty().filter { it.isFile }.associate { it.name to it.path }
    override fun open(id: String): InputStream = File(id).inputStream()
    override fun write(name: String, content: File, checkActive: () -> Unit): String {
        val partial = File(directory, "$name.partial")
        content.copyTo(partial, overwrite = true)
        return File(directory, name).also { check(partial.renameTo(it)) }.path
    }
    override fun delete(id: String) { File(id).delete() }
}

internal class SafSyncFolder(private val context: Context, private val tree: Uri) : SyncFolder {
    private val resolver get() = context.contentResolver
    private val root = DocumentsContract.getTreeDocumentId(tree)

    override fun list(): Map<String, String> = resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, root),
        arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { cursor ->
        buildMap { while (cursor.moveToNext()) cursor.getString(1)?.let { put(it, DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(0)).toString()) } }
    } ?: throw UserIoException(R.string.error_sync_folder, "Could not read the sync folder.")

    override fun open(id: String): InputStream = resolver.openInputStream(Uri.parse(id)) ?: throw UserIoException(R.string.error_sync_folder, "Could not open a synced file.")

    override fun write(name: String, content: File, checkActive: () -> Unit): String {
        val partial = create("$name.partial", content, checkActive)
        // Some providers cannot rename: the file is then written under its own name; a half-written one is not read as a whole.
        val renamed = runCatching { DocumentsContract.renameDocument(resolver, partial, name) }.getOrNull()
        if (renamed == null) runCatching { DocumentsContract.deleteDocument(resolver, partial) }
        return (renamed ?: create(name, content, checkActive)).toString()
    }

    private fun create(name: String, content: File, checkActive: () -> Unit): Uri {
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, root)
        fun failed() = UserIoException(R.string.error_sync_folder, "Could not write to the sync folder.")
        val target = DocumentsContract.createDocument(resolver, parent, "application/octet-stream", name) ?: throw failed()
        try {
            (resolver.openOutputStream(target, "w") ?: throw failed()).use { out -> CheckedInput(content.inputStream(), checkActive).use { it.copyTo(out) } }
            if (!(resolver.openInputStream(target) ?: throw failed()).use { sha256(CheckedInput(it, checkActive)) }.contentEquals(content.inputStream().use(::sha256))) throw failed()
            return target
        } catch (error: Throwable) { runCatching { DocumentsContract.deleteDocument(resolver, target) }; throw error }
    }

    override fun delete(id: String) { runCatching { DocumentsContract.deleteDocument(resolver, Uri.parse(id)) } }
}

internal fun sha256(input: InputStream): ByteArray = MessageDigest.getInstance("SHA-256").let { digest ->
    val buffer = ByteArray(64 * 1024)
    while (true) { val count = input.read(buffer); if (count < 0) break; digest.update(buffer, 0, count) }
    digest.digest()
}
private fun hex(bytes: ByteArray, digits: Int = bytes.size * 2) = bytes.joinToString("") { "%02x".format(it) }.take(digits)
internal fun syncDigest(text: String) = hex(MessageDigest.getInstance("SHA-256").digest(text.toByteArray()), 16)

/** The library as the sync sees it. Its calls come from a worker thread. */
internal interface SyncLibrary {
    /** Null while the library is loading, could not be read, or has changes that could not be saved. */
    fun read(): Pair<List<Notebook>, LibrarySettings>?
    /** Notebooks and folders the user deleted for good on this device. */
    fun purged(): Set<String>
    /**
     * Puts [replacement] in the place of notebook [id] and adds [copy]. False, changing nothing, when the notebook is open or
     * is no longer [expected] (null: not in the library).
     */
    fun replace(id: String, expected: Notebook?, replacement: Notebook, copy: Notebook? = null): Boolean
    fun replace(expected: NoteFolder?, replacement: NoteFolder): Boolean
    /** Waits until every change so far is in the database; false when it could not be saved. */
    fun settle(): Boolean
}

/** What this device knows about each item as of the last time it was in step, kept outside backups. */
internal class SyncMemory(private val file: File) {
    /** [local] is this device's content for [version]; [quick] a cheap sign that it is still the same. */
    data class Entry(val version: SyncVersion, val local: String, val quick: String)

    val entries = mutableMapOf<String, Entry>()
    init {
        runCatching {
            val json = JSONObject(file.readText())
            json.keys().forEach { key -> json.getJSONObject(key).let { entries[key] = Entry(it.version(), it.optString("local"), it.optString("quick")) } }
        }.onFailure { entries.clear() }
    }
    fun save() {
        file.parentFile?.mkdirs()
        val json = JSONObject().apply { entries.forEach { (key, entry) -> put(key, entry.version.json().put("local", entry.local).put("quick", entry.quick)) } }
        val partial = File(file.path + ".partial")
        partial.writeText(json.toString())
        partial.renameTo(file)
    }
}

internal fun SyncVersion.json(): JSONObject = JSONObject().put("rev", rev).put("history", JSONArray(history)).put("content", content).put("updatedAt", updatedAt).put("trashed", trashed).put("gone", gone)
internal fun JSONObject.version(): SyncVersion {
    val list = optJSONArray("history") ?: JSONArray()
    return SyncVersion(getString("rev"), List(list.length()) { list.getString(it) }, optString("content"), optLong("updatedAt"), optBoolean("trashed"), optBoolean("gone"))
}

/**
 * Keeps the notebooks and folders of several devices in step through [folder]. Each notebook is one `.folio` archive with
 * its version in the name and in its manifest; [SyncRules] decides, this does it. With [key] every file is sealed.
 */
internal class FolderSync(
    private val context: Context, private val folder: SyncFolder, private val library: SyncLibrary, private val memory: SyncMemory,
    private val key: SealedBackup.Key? = null, private val checkActive: () -> Unit = {},
) {
    /** [failed] items stay as they are and are tried again next time. */
    data class Result(val sent: Int, val received: Int, val copies: Int, val failed: Int, val firstFailure: Exception? = null, val waiting: Int = 0)

    private val files = NotebookFiles(context)
    private var sent = 0; private var received = 0; private var copies = 0; private var waiting = 0
    private val failures = linkedMapOf<String, Exception>()
    private val remote = mutableMapOf<String, String>()
    private val versions = mutableMapOf<SyncName, SyncVersion>()

    /** With [receive] off only this device's changes go out: a notebook may be open. */
    fun run(receive: Boolean = true): Result {
        // Nothing is noted down before the library itself is on disk, or a restart could take old notes for new ones.
        if (!library.settle()) throw UserStateException(R.string.error_sync_unsaved, "The library has unsaved changes.")
        remote.clear(); remote += folder.list()
        // A copy made in one pass is sent in the next; the last pass finds nothing to do.
        for (turn in 1..3) if (!pass(receive)) break
        remember()
        if (failures.isEmpty()) tidy()
        return Result(sent, received, copies, failures.size, failures.values.firstOrNull(), waiting)
    }

    private fun remember() { checkActive(); if (library.settle()) memory.save() }

    private fun pass(receive: Boolean): Boolean {
        waiting = 0
        val (notes, settings) = library.read() ?: throw UserStateException(R.string.error_sync_unsaved, "The library is not ready.")
        val names = remote.keys.mapNotNull(SyncName::of).groupBy { it.kind to it.id }
        val purged = library.purged()
        var changed = false; var since = 0
        fun each(kind: Char, id: String, work: () -> Boolean) {
            checkActive()
            if (!SyncName.canName(id)) return
            try { if (work()) { changed = true; if (++since >= SAVE_EVERY) { since = 0; remember() } }; failures.remove("$kind-$id") }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (wrong: SealedBackup.WrongPassword) { throw wrong }
            catch (error: Exception) { android.util.Log.w("Folio", "Could not sync an item", error); failures.putIfAbsent("$kind-$id", error) }
        }
        val folders = settings.folders.associateBy { it.id }; val byId = notes.associateBy { it.id }
        fun ids(kind: Char, own: Set<String>) = own + names.keys.filter { it.first == kind }.map { it.second } + purged.filter { "$kind-$it" in memory.entries }
        // Folders first, so that a notebook that arrives finds its own.
        ids(SyncName.FOLDER, folders.keys).forEach { id -> each(SyncName.FOLDER, id) { item(FolderItem(id, folders[id]), id in purged, names[SyncName.FOLDER to id].orEmpty(), receive) } }
        ids(SyncName.NOTE, byId.keys).forEach { id -> each(SyncName.NOTE, id) { item(NoteItem(id, byId[id]), id in purged, names[SyncName.NOTE to id].orEmpty(), receive) } }
        return changed
    }

    /** One notebook or folder on this device. */
    private abstract inner class Item(val kind: Char, val id: String) {
        abstract val exists: Boolean
        abstract val updatedAt: Long
        abstract val trashed: Boolean
        abstract fun quick(): String
        abstract fun content(): String
        abstract fun write(version: SyncVersion): File
        /** Puts what [source] holds in this item's place, and ours in a copy when [copy] names it. Returns the item as it is then; null: not now. */
        abstract fun take(source: File, copy: SyncVersion?): Item?
        abstract fun trash(): Item?
        abstract fun addCopy(source: File, version: SyncVersion): Boolean
    }

    /** True when something changed. */
    private fun item(item: Item, purged: Boolean, names: List<SyncName>, receive: Boolean): Boolean {
        val entryKey = "${item.kind}-${item.id}"
        val known = memory.entries[entryKey]
        val quick = if (item.exists) item.quick() else ""
        val local = when { !item.exists -> ""; known != null && known.quick == quick -> known.local; else -> item.content() }
        var mine: SyncVersion? = when {
            item.exists && known != null && known.local == local -> known.version
            item.exists -> SyncVersion.after(known?.version, local, item.updatedAt, item.trashed, gone = false, ::syncDigest)
            known != null && (purged || known.version.gone) -> if (known.version.gone) known.version else SyncVersion.after(known.version, "", 0, trashed = false, gone = true, ::syncDigest)
            else -> null
        }
        fun note(version: SyncVersion, content: String = local, sign: String = quick) { memory.entries[entryKey] = SyncMemory.Entry(version, content, sign) }
        // Files of versions we know are not read again: they can only be ours or older.
        val present = names.map { name -> if (mine != null && (name.rev == mine!!.rev || name.rev in mine!!.history)) SyncVersion(name.rev) else version(name) }
        when (val step = SyncRules.step(mine, present)) {
            SyncStep.InStep -> { mine?.let { if (memory.entries[entryKey]?.let { entry -> entry.version == it && entry.quick == quick } != true) note(it) }; return false }
            SyncStep.Upload -> { send(item, mine!!); note(mine!!); return true }
            is SyncStep.Take -> {
                if (!receive) { waiting++; return false }
                val version = step.version
                val now = when {
                    !version.gone -> withFile(item, version) { item.take(it, null) }
                    // A note deleted elsewhere waits in this device's Trash.
                    item.exists && !item.trashed -> item.trash()
                    else -> item
                }
                if (now == null) { waiting++; return false }
                received++
                if (now.exists) note(version, now.content(), now.quick()) else note(version)
                return true
            }
            is SyncStep.Merge -> {
                val ours = mine!!; val other = step.version; val copy = step.copy && item.kind == SyncName.NOTE
                if (step.oursStays) {
                    if (copy && (!receive || withFile(item, other) { if (item.addCopy(it, other)) item else null } == null)) { waiting++; return false }
                    val settled = ours.merging(other, ::syncDigest)
                    send(item, settled); note(settled)
                } else {
                    val now = if (receive) withFile(item, other) { item.take(it, ours.takeIf { copy }) } else null
                    if (now == null) { waiting++; return false }
                    received++
                    // Noted before it is sent: if sending fails, what is now here is theirs and not a change of ours.
                    note(other, now.content(), now.quick())
                    val settled = other.merging(ours, ::syncDigest)
                    send(now, settled); note(settled, now.content(), now.quick())
                }
                if (copy) copies++
                return true
            }
        }
    }

    private fun send(item: Item, version: SyncVersion) {
        checkActive()
        val name = SyncName(item.kind, item.id, version.rev, version.gone)
        val plain = if (version.gone) small(JSONObject().put("sync", version.json())) else item.write(version)
        put(name.file, plain)
        versions[name] = version
        sent++
    }

    private fun put(name: String, plain: File) {
        val file = if (key == null) plain else SealedBackup.sealFile(plain, key, checkActive)
        try { remote[name] = folder.write(name, file, checkActive) } finally { file.delete() }
    }

    private fun small(json: JSONObject): File = File(context.cacheDir, "sync-${UUID.randomUUID()}").apply { writeText(json.put("format", FORMAT).toString()) }

    private fun opened(name: SyncName): InputStream = open(folder.open(remote.getValue(name.file)).buffered())
    private fun open(input: InputStream) = SealedBackup.open(input) { salt, _ -> key?.takeIf { it.salt.contentEquals(salt) } }

    /** What a file says about itself; read once. */
    private fun version(name: SyncName): SyncVersion = versions.getOrPut(name) {
        val json = opened(name).use { input ->
            if (name.kind == SyncName.NOTE && !name.gone) ZipInputStream(input).use { zip ->
                check(zip.nextEntry?.name == "manifest.json") { "Not a synced notebook." }
                JSONObject(text(zip)).also { check(it.optString("format") == FolioFormat.ARCHIVE) }
            } else JSONObject(text(input)).also { check(it.optString("format") == FORMAT) }
        }
        json.getJSONObject("sync").version().also { check(it.rev == name.rev && it.gone == name.gone) { "The file does not match its name." } }
    }

    private fun text(input: InputStream): String {
        val bytes = java.io.ByteArrayOutputStream(); val buffer = ByteArray(8192)
        while (true) { val count = input.read(buffer); if (count < 0) break; bytes.write(buffer, 0, count); check(bytes.size() <= 256 * 1024) { "Too large." } }
        return bytes.toString("UTF-8")
    }

    /** A private, opened copy of [version]'s file: the folder's own may change while it is read. */
    private fun withFile(item: Item, version: SyncVersion, use: (File) -> Item?): Item? {
        val copy = ScratchFiles.claim(File(context.cacheDir, "sync-${UUID.randomUUID()}"))
        try {
            opened(SyncName(item.kind, item.id, version.rev)).use { input -> copy.outputStream().use { CheckedInput(input, checkActive).copyTo(it) } }
            return use(copy)
        } finally { copy.delete(); ScratchFiles.release(copy) }
    }

    /** Removes the files that a newer one of the same item replaces. */
    private fun tidy() {
        remote.keys.mapNotNull(SyncName::of).groupBy { "${it.kind}-${it.id}" }.forEach { (key, names) ->
            val mine = memory.entries[key]?.version ?: return@forEach
            val old = SyncRules.outdated(mine, names.map { it.rev }).toSet()
            names.filter { it.rev in old }.forEach { name -> checkActive(); remote.remove(name.file)?.let(folder::delete) }
        }
    }

    private inner class NoteItem(id: String, private val note: Notebook?) : Item(SyncName.NOTE, id) {
        override val exists get() = note != null
        override val updatedAt get() = note?.updatedAt ?: 0
        override val trashed get() = (note?.deletedAt ?: 0) > 0
        override fun quick() = quickSign(note!!)
        override fun content() = contentOf(note!!)
        override fun write(version: SyncVersion) = files.exportBackup(note!!, version.json())

        private fun read(source: File): Notebook {
            val arrived = files.importBackup(Uri.fromFile(source), keepIds = true)
            check(arrived.id == id && (note == null || note.infiniteCanvas == arrived.infiniteCanvas)) { "The file is of another notebook." }
            return arrived.copy(openedAt = note?.openedAt ?: 0, lastViewedPageId = note?.lastViewedPageId?.takeIf { last -> arrived.pages.any { it.id == last } }).withFilesOf(note)
        }
        private fun put(next: Notebook, copy: Notebook? = null) = if (library.replace(id, note, next, copy)) NoteItem(id, next) else null
        override fun take(source: File, copy: SyncVersion?): Item? {
            val arrived = read(source)
            return put(arrived, if (copy == null) null else asCopy(note!!, copy)).also { if (it == null) discard(arrived) }
        }
        override fun trash() = put(note!!.copy(deletedAt = System.currentTimeMillis()))
        override fun addCopy(source: File, version: SyncVersion): Boolean {
            val arrived = read(source)
            return library.replace(id, note, note!!, asCopy(arrived, version)).also { if (!it) discard(arrived) }
        }
        private fun discard(arrived: Notebook) { val own = note?.paths().orEmpty().toSet(); arrived.paths().filter { it !in own }.forEach { File(it).delete() } }
    }

    private inner class FolderItem(id: String, private val own: NoteFolder?) : Item(SyncName.FOLDER, id) {
        override val exists get() = own != null
        override val updatedAt get() = 0L
        override val trashed get() = (own?.deletedAt ?: 0) > 0
        override fun quick() = syncDigest(folderJson(own!!).toString())
        override fun content() = quick()
        override fun write(version: SyncVersion) = small(JSONObject().put("sync", version.json()).put("folder", folderJson(own!!)))
        private fun put(next: NoteFolder) = if (library.replace(own, next)) FolderItem(id, next) else null
        override fun take(source: File, copy: SyncVersion?): Item? {
            val arrived = readFolder(JSONObject(source.readText()).getJSONObject("folder"))
            check(arrived.id == id) { "The file is of another folder." }
            return put(arrived)
        }
        override fun trash() = put(own!!.copy(deletedAt = System.currentTimeMillis()))
        override fun addCopy(source: File, version: SyncVersion) = true
    }

    private fun Notebook.paths() = attachments.map { it.path } + pages.flatMap { page -> page.images.map { it.path } + page.texts.flatMap { it.fontFiles } }

    /** Pictures and recordings this device already has are used again instead of the copies that came with the file. */
    private fun Notebook.withFilesOf(own: Notebook?): Notebook {
        val have = own?.paths().orEmpty().filter { it.isNotBlank() }.distinct().associateBy(::fileSign)
        if (have.isEmpty()) return this
        fun same(path: String): String = if (path.isBlank()) path else have[fileSign(path)]?.also { if (it != path) File(path).delete() } ?: path
        return copy(attachments = attachments.map { it.copy(path = same(it.path)) }, pages = pages.map { page ->
            page.copy(images = page.images.map { it.copy(path = same(it.path)) }, texts = page.texts.map { text -> if (text.fontFiles.isEmpty()) text else text.copy(fontFiles = text.fontFiles.map(::same)) })
        })
    }

    /** What a notebook holds, whatever this device calls its files, when it was opened last and on which page. */
    private fun contentOf(note: Notebook): String {
        val digest = MessageDigest.getInstance("SHA-256")
        fun named(path: String) = if (path.isBlank()) path else fileSign(path)
        NotebookStorage.writeNotebookJson(note.bare().copy(attachments = note.attachments.map { it.copy(path = named(it.path)) }), { digest.update(it.toByteArray()) }) { page ->
            checkActive()
            NotebookJson.page(page.copy(images = page.images.map { it.copy(path = named(it.path)) }, texts = page.texts.map { text -> if (text.fontFiles.isEmpty()) text else text.copy(fontFiles = text.fontFiles.map(::named)) }))
        }
        return hex(digest.digest(), 32)
    }

    companion object {
        const val FORMAT = "application/vnd.folio.sync+json"
        private const val SAVE_EVERY = 20
        private val fileSigns = java.util.concurrent.ConcurrentHashMap<String, String>()

        /** A file's content as a short name; files in the library are written once and never change. */
        internal fun fileSign(path: String): String {
            val file = File(path)
            if (!file.isFile) return "missing"
            return fileSigns.getOrPut("$path:${file.length()}") { hex(file.inputStream().use(::sha256), 32) }
        }

        internal fun Notebook.bare() = copy(openedAt = 0, lastViewedPageId = null, updatedAt = 0)

        /** Changes with every edit, without writing out the ink: two points and the count stand for a stroke. */
        internal fun quickSign(note: Notebook): String {
            val digest = MessageDigest.getInstance("SHA-256")
            NotebookStorage.writeNotebookJson(note.bare().copy(pages = emptyList()), { digest.update(it.toByteArray()) })
            val numbers = java.nio.ByteBuffer.allocate(8)
            note.pages.forEach { page ->
                var sum = page.copy(strokes = emptyList()).hashCode().toLong()
                page.strokes.forEach { stroke ->
                    sum = sum * 31 + stroke.copy(points = emptyList()).hashCode()
                    sum = (sum * 31 + stroke.points.size) * 31 + stroke.points.firstOrNull().hashCode()
                    sum = sum * 31 + stroke.points.lastOrNull().hashCode()
                }
                numbers.clear(); digest.update(numbers.putLong(sum).array())
            }
            return hex(digest.digest(), 32)
        }

        /** The version that gave way, as a notebook of its own. Every device makes the same one, so it is not made twice. */
        internal fun asCopy(note: Notebook, version: SyncVersion): Notebook {
            fun id(of: String) = UUID.nameUUIDFromBytes("$of ${version.content}".toByteArray()).toString()
            return note.copy(id = id(note.id), title = "${note.title} (2)", openedAt = 0, lastViewedPageId = null, pages = note.pages.map { it.copy(id = id(it.id)) })
        }
    }
}
