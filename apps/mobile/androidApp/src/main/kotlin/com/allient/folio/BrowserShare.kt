package com.allient.folio

import android.app.Activity
import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.allient.folio.home.FOLIO_DROP
import com.allient.folio.home.LibrarySettings
import com.allient.folio.home.NoteFolder
import com.allient.folio.home.coverPicture
import com.allient.folio.home.folderTree
import com.allient.folio.home.parentOf
import com.allient.folio.home.withSubfolders
import com.allient.folio.link.ViewAsk
import com.allient.folio.link.ViewReply
import com.allient.folio.link.ViewServer
import com.allient.folio.link.ViewerSide
import com.allient.folio.reader.ReaderDocument
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Monitor
import com.composables.icons.lucide.Tablet
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject

/** Opens **Show in a browser** for the note on the screen; null where that can't be done. */
internal val LocalShareNote = staticCompositionLocalOf<(() -> Unit)?> { null }

internal sealed interface ShareState {
    data object Waiting : ShareState
    data class Asking(val question: LinkState.Asking) : ShareState { val since = android.os.SystemClock.elapsedRealtime() }
    data class Watching(val browser: String) : ShareState
    data object Blocked : ShareState
    data object Failed : ShareState
}

/**
 * **Show in a browser**: the web app of `packages/viewer` shows [note], or with [all] every note, to a browser on the same
 * network the person said yes to. With all notes shown it also gets the books and can organise the library ([LibraryChange]). It goes on while the person works, until they stop it or leave Folio. The pages are drawn
 * here and sent as pictures, so they look the same as on the tablet.
 *
 * State and the public functions belong to the main thread; [ViewerSide] is called by the server.
 */
internal class BrowserShare(private val context: Context, private val post: (() -> Unit) -> Unit, private val files: NotebookFiles, private val change: BrowserShare.(LibraryChange) -> Boolean = { false }, idleMs: Long = IdleStop.LIMIT_MS,
    private val importNotebook: (File, Boolean, String?) -> ReceivedFile = { _, _, _ -> ReceivedFile.Refused }, private val importBook: (File, String?) -> Boolean) : ViewerSide {
    var state by mutableStateOf<ShareState>(ShareState.Waiting); private set
    var address by mutableStateOf<String?>(null); private set
    /** The reader's controls, a window over the page, show the sign themselves: under them it could not be touched. */
    var signInDialog by mutableStateOf(false)
    /** The dialog is on the screen. Sharing goes on without it once a browser is watching. */
    var open by mutableStateOf(false); private set
    var running by mutableStateOf(false); private set
    var all by mutableStateOf(false); private set
    var offline by mutableStateOf(false); private set
    private var server: ViewServer? = null
    /** Who is connected, also while another browser's question is showing. */
    private var watcher: ShareState.Watching? = null
    private val application = context.applicationContext as Application

    /** What the server's threads read: replaced as a whole, never changed. */
    private class Shared(val notes: List<Notebook>, val library: LibrarySettings, val live: String?, val only: String?, val books: List<ReaderDocument> = emptyList())
    @Volatile private var shared = Shared(emptyList(), LibrarySettings(), null, null)

    override val name: String = Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)?.takeIf { it.isNotBlank() } ?: Build.MODEL

    /** Shows the dialog, for the note [id] or for all of them. */
    fun show(id: String?) {
        if (!running) { all = id == null; shared = Shared(shared.notes, shared.library, shared.live, id, shared.books) }
        open = true
    }

    fun start() {
        if (server != null) return
        val next = try { ViewServer(this, ViewServer.PORT, SITE, context.packageName.endsWith(".dev")) { context.assets.open("viewer/index.html").use { it.readBytes() } } }
        catch (_: java.io.IOException) { state = ShareState.Failed; return }
        ReceivedBooks.clean(context)
        next.offline = offline; next.start(); server = next
        running = true; state = ShareState.Waiting; current = this; idle.begin()
        leaving = LeavingFolio(::stop).also(application::registerActivityLifecycleCallbacks)
        refreshAddress()
    }

    /** From a note the person may widen the sharing to all of them, and back. */
    val canChooseAll get() = shared.live != null

    fun refreshAddress() { address = server?.let { server -> localAddress()?.let { if (server.port == ViewServer.PORT) it else "$it:${server.port}" } } }
    /** Where the web app is when it comes from here. */
    val offlineAddress get() = address?.let { "http://${it.substringBefore(':')}:${server?.port}" }

    /** Nobody watches for a while: the server is never left on by itself. */
    private val idle = IdleStop(idleMs) { if (state is ShareState.Asking) false else { stop(); true } }

    fun stop() {
        idle.end()
        leaving?.let(application::unregisterActivityLifecycleCallbacks); leaving = null
        server?.close(); server = null; watcher = null
        (state as? ShareState.Asking)?.question?.reply?.complete(false)
        if (current === this) current = null
        running = false; open = false; offline = false; state = ShareState.Waiting
    }

    /** Closing the dialog ends a sharing nobody is watching. */
    fun dismiss() { when (val now = state) { is ShareState.Asking -> answer(now.question, false); is ShareState.Watching -> open = false; else -> stop() } }
    /** A yes counts only once the question was there long enough to read: another may have come up under a double tap or a writing pen. */
    fun answer(question: LinkState.Asking, yes: Boolean) {
        val asked = (state as? ShareState.Asking)?.takeIf { it.question === question } ?: return
        if (!yes || android.os.SystemClock.elapsedRealtime() - asked.since >= READING_MS) question.reply.complete(yes)
    }
    fun changeOffline(on: Boolean) { offline = on; server?.offline = on }
    fun changeAll(on: Boolean) { val only = shared.live; if (!on && only == null) return; all = on; shared = Shared(shared.notes, shared.library, shared.live, if (on) null else only, shared.books); server?.changed() }

    /** Called on every change of the library or of the note on the screen ([live]). */
    fun update(notes: List<Notebook>, library: LibrarySettings, live: String? = shared.live, books: List<ReaderDocument> = shared.books) {
        // The same list again when the books did not change, so [bookList] need not ask the disk about each on every stroke.
        val kept = if (books === shared.books || books === booksGiven) shared.books else books.filter { it.deletedAt == 0L }
        booksGiven = books
        shared = Shared(notes, library, live, shared.only, kept)
        // The one note that was shown was closed.
        if (running && !all && live != shared.only) stop() else server?.changed()
    }

    private var booksGiven: List<ReaderDocument>? = null
    private var leaving: LeavingFolio? = null

    // From here on the server's threads call.

    override fun approve(name: String, code: String, gone: () -> Boolean): Boolean {
        val question = LinkState.Asking(name, code)
        var wasOpen = true
        post { if (running) { wasOpen = open; state = ShareState.Asking(question); open = true } else question.reply.complete(false) }
        val yes = question.await(gone)
        // Also after a yes: the browser may be gone by now, and otherwise [watching] follows.
        post { if ((state as? ShareState.Asking)?.question === question) { state = watcher ?: ShareState.Waiting; open = wasOpen && !yes } }
        return yes
    }
    override fun blocked() = post { if (running && state !is ShareState.Watching) state = ShareState.Blocked }
    override fun watching(name: String) { opened = null; sent.clear(); post { if (running) { idle.end(); watcher = ShareState.Watching(name).also { state = it }; open = false } } }
    override fun left(name: String) = post { if (running && watcher?.browser == name) { watcher = null; if (state is ShareState.Watching) state = ShareState.Waiting; idle.begin() } }

    /** The note the browser looks at, its pages as they were sent and the number each got: a page is a new object after every change. */
    private var opened: String? = null
    private var versions: Map<String, Pair<NotebookPage, Int>> = emptyMap()
    private var revision = 0
    /** What the browser has of each kind, so the same is never sent twice. */
    private val sent = HashMap<Int, ByteArray>()

    private fun Shared.visible() = if (only != null) notes.filter { it.id == only } else notes.filter { it.deletedAt == 0L }
    private fun Shared.note(id: String?) = visible().firstOrNull { it.id == id }
    private fun Notebook.shownPages() = if (infiniteCanvas) pages.take(1) else pages
    private fun Notebook.shape() = if (infiniteCanvas) 1.6f else widePageAspect ?: 1.6f
    private fun Notebook.currentPage() = shownPages().indexOfFirst { it.id == lastViewedPageId }.coerceAtLeast(0)

    override fun news(): List<ViewReply> {
        val now = shared
        val news = mutableListOf(ViewReply.LIBRARY to now.list())
        now.note(opened)?.let { news += ViewReply.NOTE to it.outline() }
        return news.filter { (kind, bytes) -> !bytes.contentEquals(sent[kind]) }.map { (kind, bytes) -> sent[kind] = bytes; ViewReply(kind, bytes) }
    }

    private fun Shared.list(): ByteArray {
        val visible = visible()
        val folders = if (only == null) library.activeFolders else emptyList()
        val known = folders.mapTo(HashSet()) { it.id }
        val json = JSONObject().put("all", only == null).put("pick", true).put("live", live?.takeIf { id -> visible.any { it.id == id } } ?: JSONObject.NULL)
            .put("folders", JSONArray(folders.folderTree().map { (folder, depth) ->
                val inside = folders.withSubfolders(setOf(folder.id))
                JSONObject().put("id", folder.id).put("title", folder.name).put("depth", depth).put("parent", folders.parentOf(folder) ?: JSONObject.NULL).put("color", folder.color).put("style", folder.style).put("notes", JSONArray(visible.filter { it.folderId in inside }.map { it.id }))
            }))
            .put("notes", JSONArray(visible.sortedByDescending { it.updatedAt }.map {
                // To the minute, or every stroke would send the list again.
                JSONObject().put("id", it.id).put("title", it.title).put("pages", it.pages.size).put("canvas", it.infiniteCanvas).put("at", it.updatedAt.toMinute()).put("shape", it.shape().toDouble())
                    .put("opened", it.openedAt.toMinute()).put("made", it.createdAt.toMinute()).put("favorite", it.favorite).put("folder", it.folderId?.takeIf(known::contains) ?: JSONObject.NULL)
                    .apply { if (it.endlessPage != null) put("endless", true) }
                    // Another one for another cover, and nothing about it: an own picture is a path.
                    .apply { it.coverChoice()?.let { cover -> put("cover", Integer.toHexString(cover.hashCode())) } }
            }))
        // An older page does not look for these; a newer one without them offers no changes.
        if (only == null) json.put("edit", true).put("add", true).put("books", bookList(known))
        return json.toString().toByteArray()
    }
    private fun Long.toMinute() = this / 60_000 * 60_000
    /** The one made last: each asks the disk about every book, and the notes change far more often. */
    private var booksBefore: Triple<List<ReaderDocument>, Set<String>, JSONArray>? = null
    private fun Shared.bookList(known: Set<String>) = booksBefore?.takeIf { it.first === books && it.second == known }?.third ?: JSONArray(books.map { book ->
        val file = book.file()
        JSONObject().put("id", book.id).put("title", book.title).put("author", book.author).put("format", book.format).put("pages", book.pageCount).put("progress", book.progress.takeIf { it.isFinite() } ?: 0.0)
            .put("opened", book.openedAt.toMinute()).put("made", book.createdAt.toMinute()).put("favorite", book.favorite).put("folder", book.folderId?.takeIf(known::contains) ?: JSONObject.NULL)
            .put("cover", book.cover() != null).put("size", file?.length() ?: 0L)
    }).also { booksBefore = Triple(books, known, it) }
    /** Only from the reader's own folder, whatever the database says. */
    private fun own(path: String) = path.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.isFile && it.canonicalPath.startsWith(context.filesDir.canonicalPath + File.separator) }
    private fun ReaderDocument.file() = own(path)
    private fun ReaderDocument.cover() = own(coverPath)?.takeIf { it.length() in 1..MAX_COVER }
    private fun Shared.book(id: String) = if (only == null) books.firstOrNull { it.id == id } else null

    private fun Notebook.outline(): ByteArray {
        versions = shownPages().associate { page -> page.id to (versions[page.id]?.takeIf { it.first === page } ?: (page to ++revision)) }
        // An endless page goes over sheet by sheet: the browser puts them together without a gap, an older one shows pages.
        val sheets = endlessPage?.let { page -> List(page.endlessSheets()) { page } }
        return JSONObject().put("id", id).put("title", title).put("current", currentPage()).apply { if (sheets != null) put("endless", true) }
            .put("pages", JSONArray((sheets ?: shownPages()).map { JSONArray().put(versions.getValue(it.id).second).put(shape().toDouble()) })).toString().toByteArray()
    }

    override fun answer(ask: Int, body: ByteArray): ViewReply? {
        val now = shared
        val nothing = ViewReply(ViewReply.NONE)
        return try {
            when (ask) {
                ViewAsk.OPEN -> { opened = String(body); sent.remove(ViewReply.NOTE); server?.changed(); null }
                ViewAsk.PAGE -> {
                    val note = now.note(opened) ?: return nothing
                    val index = if (body.size == 2) ByteBuffer.wrap(body).short.toInt() and 0xFFFF else return nothing
                    val endless = note.endlessPage?.takeIf { index < it.endlessSheets() }
                    val page = endless ?: note.shownPages().getOrNull(index) ?: return nothing
                    // A page changed since its number was sent gets the number of the next news.
                    val known = versions[page.id]?.takeIf { it.first === page }?.second ?: (++revision).also { versions = versions + (page.id to (page to it)) }
                    ViewReply(ViewReply.PAGE, draw(note, page, PAGE_SCALE, if (endless != null) index else 0), revision = known)
                }
                // `id`, or `id` and the number of one of its pages.
                ViewAsk.THUMB -> String(body).lines().let { asked -> now.note(asked[0])?.let { note -> note.shownPages().getOrNull(if (asked.size > 1) asked[1].toIntOrNull() ?: -1 else note.currentPage())?.let { ViewReply(ViewReply.THUMB, draw(note, it, THUMB_SCALE)) } } } ?: nothing
                ViewAsk.PDF -> now.note(String(body))?.let { note -> files.exportPdf(note).let { file -> ViewReply(ViewReply.PDF, file.length()) { Disposable(file) } } } ?: nothing
                ViewAsk.SEARCH -> {
                    val words = String(body)
                    ViewReply(ViewReply.FOUND, JSONArray(now.visible().filter { note -> matchesAll(words, note.words()) }.map { it.id } +
                        if (now.only == null) now.books.filter { matchesAll(words, listOf(it.title, it.author)) }.map { it.id } else emptyList()).toString().toByteArray())
                }
                // Of a book, or of a notebook whose `cover` the list has.
                ViewAsk.COVER -> String(body).let { id -> now.book(id)?.cover()?.readBytes() ?: now.note(id)?.coverChoice()?.let(::drawCover) }?.let { ViewReply(ViewReply.THUMB, it) } ?: nothing
                ViewAsk.FILE -> String(body).lines().let { file(now, it[0], it.getOrElse(1) { "" }, it.getOrNull(2)) } ?: nothing
                ViewAsk.CHANGE -> ViewReply(ViewReply.CHANGED, index = if (now.only == null && LibraryChange.read(String(body))?.let(::make) == true) 1 else 0)
                else -> nothing
            }
        } catch (error: Exception) { AppAnalytics.recordFailure(error, "browser_share"); nothing }
        catch (error: OutOfMemoryError) { AppAnalytics.recordFailure(error, "browser_share"); nothing }
    }

    /** What the browser saves: a note as PDF, whole or only the [pages] it lists (`0,2,3`), or as a Folio file, or a book as it was added. */
    private fun file(now: Shared, format: String, id: String, pages: String?): ViewReply? {
        if (format == "book") return now.book(id)?.file()?.let { file -> ViewReply(ViewReply.FILE, file.length()) { file.inputStream().buffered() } }
        val note = now.note(id) ?: return null
        val file = when (format) { "pdf" -> files.exportPdf(if (pages == null || note.endlessPage != null) note else note.only(pages) ?: return null); "folio" -> files.exportBackup(note); else -> return null }
        return ViewReply(ViewReply.FILE, file.length()) { Disposable(file) }
    }

    /** The note with only the pages numbered in [list], in its own order; null when one of them is not there. */
    private fun Notebook.only(list: String): Notebook? {
        val shown = shownPages()
        val chosen = list.split(',').mapTo(HashSet()) { it.toIntOrNull()?.takeIf(shown.indices::contains) ?: return null }
        return copy(pages = shown.filterIndexed { index, _ -> index in chosen })
    }

    /** Makes the change on the main thread, where the library lives, if all notes are still shown by then. */
    private fun make(asked: LibraryChange): Boolean {
        val made = java.util.concurrent.CompletableFuture<Boolean>()
        post { if (!made.isDone) made.complete(running && shared.only == null && change(asked)) }
        return try { made.get(5, java.util.concurrent.TimeUnit.SECONDS) } catch (_: java.util.concurrent.TimeoutException) { made.complete(false); false }
    }

    private fun Notebook.words() = listOf(title) + tags + this.pages.flatMap { page -> page.texts.map { it.text } + page.blocks.filter { it.kind == InkBlock.Sticky }.map { it.text } + page.outline }

    @Suppress("DEPRECATION")
    private fun draw(note: Notebook, page: NotebookPage, scale: Float, sheet: Int = 0): ByteArray = webp(files.pagePicture(note, page, scale, sheet))
    private fun webp(bitmap: Bitmap) = try { ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.WEBP, 90, it) }.toByteArray() } finally { bitmap.recycle() }

    private fun Notebook.coverChoice(): String? = if (infiniteCanvas) null else NotebookCovers.choiceOf(this).ifEmpty { null }
    /** The cover as a book with its rounded corners; the picture kept in memory is shared, so only the drawn one is let go. */
    private fun drawCover(choice: String): ByteArray {
        val own = NotebookCovers.ownImage(choice)?.let { NotebookImageStore.get(it, context.filesDir, true, COVER_WIDTH * 2) }?.asImageBitmap()
        return webp(runBlocking { coverPicture(choice, COVER_WIDTH, own) }.asAndroidBitmap())
    }

    /** Reads a file made only for this and deletes it. */
    private class Disposable(private val file: File) : java.io.FilterInputStream(file.inputStream().buffered()) { override fun close() { super.close(); file.delete() } }

    override fun expectBook(name: String, size: Long) = if (shared.only != null) null else ReceivedBooks.expect(context, name, size)
    override fun takeBook(file: File) = ReceivedBooks.take(file, false) { shared.only == null && importBook(it, null) }

    override fun expectFile(about: String, size: Long) = if (shared.only != null) null else AddedFile.expect(context, about, size)
    override fun takeFile(about: String, file: File) = shared.let { now -> AddedFile.take(about, file, now.library.activeFolders.takeIf { now.only == null }, importNotebook, importBook) }

    companion object {
        const val SITE = "https://folio.allient.io"
        private const val PAGE_SCALE = 1.4f
        private const val THUMB_SCALE = .3f
        private const val COVER_WIDTH = 360
        private const val MAX_COVER = 8L * 1024 * 1024
        const val READING_MS = 1000L
        /** The one that is running, for the reader, which is a screen of its own. */
        var current by mutableStateOf<BrowserShare?>(null); private set
    }
}

/** Makes a [change] a browser asked for, and tells it at once: with the reader in front, the library's screen does not. */
internal fun organise(change: LibraryChange, repository: NotebookViewModel, reader: ReaderViewModel, copyTitle: (String) -> String, share: BrowserShare): Boolean {
    if (repository.loading || repository.loadError != null || reader.loading) return false
    val done = change.apply(repository.notebooks, repository.library, reader.documents, copyTitle) ?: return false
    if (done.notes !== repository.notebooks || done.library !== repository.library) { repository.saveAll(done.notes, done.library); share.update(repository.notebooks, repository.library) }
    if (done.books.isNotEmpty()) reader.organise(done.books, { share.update(repository.notebooks, repository.library, books = reader.documents) }, change::book)
    return true
}

/** Calls [stop] after [limit] without anybody connected, and again later while it answers false. For the main thread. */
internal class IdleStop(private val limit: Long, private val stop: () -> Boolean) {
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val over: Runnable = Runnable { if (!stop()) begin() }
    fun begin() { end(); handler.postDelayed(over, limit) }
    fun end() = handler.removeCallbacks(over)
    companion object { const val LIMIT_MS = 10 * 60_000L }
}

/** Calls [stop] when the last of Folio's screens is gone: the reader is one of its own. It counts from now on, so each sharing needs a new one. */
internal class LeavingFolio(private val stop: () -> Unit) : Application.ActivityLifecycleCallbacks {
    private var away = 0
    override fun onActivityStarted(activity: Activity) { away-- }
    override fun onActivityStopped(activity: Activity) { if (++away > 0 && !activity.isChangingConfigurations) { away = 0; stop() } }
    override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}

/** What became of a file from a browser or a computer. The order is part of the protocol: the other side gets the ordinal. */
internal enum class ReceivedFile { Refused, Added, WholeLibrary }

internal val FOLIO_ARCHIVES = setOf("folio", "knotes")

/** What a browser or a computer says about a file it sends ([ViewAsk.ADD], [com.allient.folio.link.LinkAsk.ADD]): its name, what it becomes, and the folder it goes in. */
internal class AddedFile(val name: String, val how: How, val folder: String?) {
    /** [Notebook] keeps the look of a Word or PowerPoint file, [Editable] its text; for the other files they are the same. */
    enum class How(val kinds: Set<String>) {
        Book(setOf("pdf", "epub")), Notebook(Book.kinds + NOTEBOOK_ONLY_IMPORTS.keys), Editable(Notebook.kinds), Folio(FOLIO_ARCHIVES)
    }
    companion object {
        fun read(about: String): AddedFile? = try {
            val json = JSONObject(about)
            How.entries.firstOrNull { it.name.lowercase() == json.getString("as") }?.let { AddedFile(json.getString("name"), it, json.optString("folder").ifEmpty { null }) }
        } catch (_: org.json.JSONException) { null }

        fun expect(context: Context, about: String, size: Long): File? = read(about)?.let { ReceivedBooks.expect(context, it.name, size, it.how.kinds) }

        /** Puts [file] in the library, in the folder it asks for when that is one of [folders]; without them nothing is taken. Returns the answer for the other side. */
        fun take(about: String, file: File, folders: List<NoteFolder>?, importNotebook: (File, Boolean, String?) -> ReceivedFile, importBook: (File, String?) -> Boolean): Int =
            ReceivedBooks.take(file, ReceivedFile.Refused) { whole ->
                val asked = read(about); val folder = asked?.folder?.takeIf { id -> folders.orEmpty().any { it.id == id } }
                when {
                    asked == null || folders == null -> ReceivedFile.Refused
                    asked.how == How.Book -> if (importBook(whole, folder)) ReceivedFile.Added else ReceivedFile.Refused
                    else -> importNotebook(whole, asked.how == How.Editable, folder)
                }
            }.ordinal
    }
}

/** Files on their way here from a browser or a computer, each in a folder of its own until it is in the library. */
internal object ReceivedBooks {
    private fun folder(context: Context) = File(context.cacheDir, "exports/received")

    /** Where to put the file called [name], or null when it is not one of [kinds], or too big. */
    fun expect(context: Context, name: String, size: Long, kinds: Set<String> = AddedFile.How.Book.kinds): File? {
        val kind = name.substringAfterLast('.', "").lowercase()
        if (size > ReaderStore.MAX_DOCUMENT_BYTES || kind !in kinds) return null
        val title = name.substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.').toSafeFileName("Book").withinBytes(240) + ".$kind"
        // It is there twice for a moment: here and in the reader's folder.
        if (context.cacheDir.usableSpace < size * 2 + 100L * 1024 * 1024) return null
        return File(folder(context), "${UUID.randomUUID()}/$title").apply { parentFile?.mkdirs() }
    }
    fun <T> take(file: File, failed: T, import: (File) -> T): T = try { import(file) } catch (_: Exception) { failed } finally { file.delete(); file.parentFile?.delete() }
    /** Removes files that never arrived whole because Folio was closed. */
    fun clean(context: Context) { folder(context).listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 3_600_000 }?.forEach { it.deleteRecursively() } }
}

/** Cut to [limit] bytes: Android allows 255 in a file name, and a letter of Hindi or Chinese takes three. */
private fun String.withinBytes(limit: Int): String {
    var end = length
    while (substring(0, end).toByteArray().size > limit) end--
    return substring(0, if (end in 1 until length && this[end - 1].isHighSurrogate()) end - 1 else end).trim()
}

/** Waits up to two minutes for the person, or until the other side is [gone]. */
internal fun LinkState.Asking.await(gone: () -> Boolean): Boolean {
    val until = android.os.SystemClock.elapsedRealtime() + 120_000
    while (!reply.isDone && !gone() && android.os.SystemClock.elapsedRealtime() < until) {
        try { reply.get(200, java.util.concurrent.TimeUnit.MILLISECONDS) } catch (_: java.util.concurrent.TimeoutException) { }
    }
    return reply.getNow(false)
}

/** The dialog of [share], and while a browser is watching a small sign that says so. [onComputer] shows the notes to the desktop app instead; without it there is no tab for that. */
@Composable
internal fun BrowserShareUi(share: BrowserShare, aboveBar: Dp = 0.dp, onComputer: (() -> Unit)? = null) {
    val context = LocalContext.current; val view = LocalView.current
    var allowed by androidx.compose.runtime.remember(share.open) { mutableStateOf(ComputerLink.allowed(context)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    LaunchedEffect(share.open, allowed) { if (share.open && allowed) share.start() }
    LaunchedEffect(share.running) { while (share.running) { delay(3000); share.refreshAddress() } }
    // A sleeping screen would end the sharing.
    DisposableEffect(view, share.running) { val before = view.keepScreenOn; if (share.running) view.keepScreenOn = true; onDispose { view.keepScreenOn = before } }
    if (share.open) Dialog(onDismissRequest = share::dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // The steps get a big window; a question and a state are short.
        FolioDialogSurface(Modifier.semantics { testTagsAsResourceId = true }.padding(16.dp).widthIn(max = if (allowed && share.state == ShareState.Waiting) 600.dp else 480.dp).fillMaxWidth()) { BrowserShareContent(share, allowed, onComputer) { ask.launch(ComputerLink.PERMISSION) } }
    }
    if (!share.signInDialog) BrowserShareSign(share, aboveBar)
}

@Composable
internal fun BrowserShare.sign() = (state as? ShareState.Watching)?.let { stringResource(R.string.share_watching, it.browser) } ?: stringResource(R.string.share_waiting)

/** Says that notes are being shown, with **Stop**, on whichever screen of Folio is in front. */
@Composable
internal fun BrowserShareSign(share: BrowserShare, aboveBar: Dp) {
    // Also after a browser left: it may come back, and the person should know that the sharing goes on.
    if (share.running && !share.open) SharingSign("browser-share", share.sign(), aboveBar, { share.show(null) }, share::stop)
}

/** Says, over everything, that notes are being shown elsewhere, with a way to stop it. */
@Composable
internal fun SharingSign(tag: String, text: String, aboveBar: Dp, onOpen: (() -> Unit)?, onStop: () -> Unit) {
    Box(Modifier.fillMaxSize().navigationBarsPadding().padding(12.dp).padding(bottom = aboveBar), Alignment.BottomCenter) { SharingPill(tag, text, onOpen, onStop) }
}

@Composable
private fun SharingPill(tag: String, text: String, onOpen: (() -> Unit)?, onStop: () -> Unit) {
    Surface(shape = CircleShape, color = FolioColors.Surface, shadowElevation = 4.dp) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp).testTag("$tag-sign"), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
            TextButton(onOpen ?: {}, Modifier.heightIn(min = 48.dp).widthIn(max = 260.dp).testTag("$tag-open"), enabled = onOpen != null) { Text(text, color = FolioColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            TextButton(onStop, Modifier.heightIn(min = 48.dp).testTag("$tag-stop")) { Text(stringResource(R.string.share_stop)) }
        }
    }
}

/**
 * For a screen that has controls at every edge: the signs of the browser and the computer in a strip of their own above [content],
 * so they cover nothing, with all that [BrowserShareUi] and [ComputerLinkUi] do besides.
 */
@Composable
internal fun SharingAbove(content: @Composable () -> Unit) {
    val browser = BrowserShare.current; val computer = ComputerLink.current
    if (browser != null) { DisposableEffect(browser) { browser.signInDialog = true; onDispose { browser.signInDialog = false } }; BrowserShareUi(browser) }
    if (computer != null) { DisposableEffect(computer) { computer.signInDialog = true; onDispose { computer.signInDialog = false } }; ComputerLinkUi(computer) }
    val top = WindowInsets.displayCutout.only(WindowInsetsSides.Top); val shown = browser != null || computer != null
    Column(Modifier.fillMaxSize().background(FolioColors.Background).semantics { testTagsAsResourceId = true }) {
        if (shown) FlowRow(Modifier.fillMaxWidth().windowInsetsPadding(top).padding(4.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Arrangement.spacedBy(4.dp)) {
            if (browser != null) SharingPill("browser-share", browser.sign(), { browser.show(null) }, browser::stop)
            if (computer != null) SharingPill("computer-link", computer.sign(), null, computer::stop)
        }
        Box(Modifier.weight(1f).then(if (shown) Modifier.consumeWindowInsets(top) else Modifier)) { content() }
    }
}

/** The two answers to a code, side by side and equally easy to reach. */
@Composable
internal fun CodeAnswers(tag: String, ready: Boolean, onAnswer: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
    OutlinedButton({ onAnswer(false) }, Modifier.weight(1f).heightIn(min = 52.dp).testTag("$tag-no")) { Text(stringResource(R.string.link_no), textAlign = TextAlign.Center) }
    Button({ onAnswer(true) }, Modifier.weight(1f).heightIn(min = 52.dp).testTag("$tag-yes"), enabled = ready) { Text(stringResource(R.string.link_yes), textAlign = TextAlign.Center) }
}

/** Where the desktop app is downloaded. */
internal const val DESKTOP_PAGE = "folio.allient.io/desktop"

/** This device and the other one, with a line between them. */
@Composable
private fun TwoDevices() = Row(Modifier.testTag("browser-share-picture").padding(bottom = 14.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
    val ink = MaterialTheme.colorScheme.primary
    LucideGlyph(Lucide.Tablet, Modifier.size(40.dp), ink)
    repeat(3) { Box(Modifier.size(5.dp).background(ink, CircleShape)) }
    LucideGlyph(Lucide.Monitor, Modifier.size(48.dp), ink)
}

/** One of the things to do, in order. [below]: what it needs, like an address. */
@Composable
private fun ShareStep(number: Int, text: String, below: @Composable () -> Unit = {}) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp)) {
    Box(Modifier.size(28.dp).background(MaterialTheme.colorScheme.primary, CircleShape), Alignment.Center) {
        Text("$number", color = MaterialTheme.colorScheme.onPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
    Column(Modifier.weight(1f).padding(top = 3.dp)) { Text(text, fontSize = 15.sp, lineHeight = 22.sp, color = FolioColors.Ink); below() }
}

/** The two ways to see the notes on a computer. */
@Composable
private fun ShareTabs(app: Boolean, onApp: (Boolean) -> Unit) = Row(Modifier.padding(bottom = 20.dp).fillMaxWidth().background(FolioColors.Background, RoundedCornerShape(12.dp)).padding(4.dp).selectableGroup()) {
    for ((forApp, label) in listOf(false to R.string.share_tab_browser, true to R.string.share_tab_app)) {
        val on = app == forApp
        Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(9.dp)).background(if (on) MaterialTheme.colorScheme.primary else Color.Transparent)
            .selectable(on, role = Role.Tab) { onApp(forApp) }.testTag(if (forApp) "browser-share-tab-app" else "browser-share-tab-browser").padding(horizontal = 8.dp, vertical = 6.dp), Alignment.Center) {
            Text(stringResource(label), fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, color = if (on) MaterialTheme.colorScheme.onPrimary else FolioColors.Ink)
        }
    }
}

@Composable
private fun BrowserShareContent(share: BrowserShare, allowed: Boolean, onComputer: (() -> Unit)?, onAllow: () -> Unit) {
    val state = share.state
    Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp).semantics { liveRegion = LiveRegionMode.Polite }.testTag("browser-share"), horizontalAlignment = Alignment.CenterHorizontally) {
        @Composable fun Heading(text: String, modifier: Modifier = Modifier) = Text(text, modifier, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, color = FolioColors.Ink, textAlign = TextAlign.Center)
        @Composable fun Body(text: String) = Text(text, Modifier.padding(top = 8.dp), fontSize = 15.sp, lineHeight = 22.sp, color = FolioColors.Muted, textAlign = TextAlign.Center)
        @Composable fun Address(text: String, tag: String) = LinkSlip(text, Modifier.padding(top = 8.dp).testTag(tag))
        @Composable fun Choice(title: String, detail: String, on: Boolean, tag: String, change: (Boolean) -> Unit) =
            Row(Modifier.padding(top = 12.dp).fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = change).heightIn(min = 56.dp).testTag(tag), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = FolioColors.Ink)
                    Text(detail, fontSize = 13.sp, lineHeight = 18.sp, color = FolioColors.Muted)
                }
                Switch(on, null)
            }
        // Only while nobody is connected or asking, and for the whole library: the desktop app always gets all of it.
        val tabs = onComputer != null && share.all && (!allowed || state !is ShareState.Asking && state !is ShareState.Watching)
        var app by rememberSaveable { mutableStateOf(false) }
        if (tabs) ShareTabs(app) { app = it }
        when {
            tabs && app -> {
                TwoDevices()
                Heading(FOLIO_DROP); Body(stringResource(R.string.share_app_lead))
                Column(Modifier.padding(top = 20.dp, bottom = 8.dp), Arrangement.spacedBy(16.dp)) {
                    ShareStep(1, stringResource(R.string.share_app_step_get)) { Address(DESKTOP_PAGE, "browser-share-download") }
                    ShareStep(2, stringResource(R.string.share_app_step_wifi))
                    ShareStep(3, stringResource(R.string.share_app_step_start, stringResource(R.string.share_app_start)))
                    ShareStep(4, stringResource(R.string.share_app_step_connect))
                }
                Button({ onComputer?.invoke() }, Modifier.padding(top = 12.dp).heightIn(min = 48.dp).testTag("browser-share-app-start")) { Text(stringResource(R.string.share_app_start)) }
            }
            !allowed -> {
                Heading(stringResource(R.string.link_permission_title)); Body(stringResource(R.string.share_permission_body))
                Button(onAllow, Modifier.padding(top = 16.dp).heightIn(min = 48.dp).testTag("browser-share-allow")) { Text(stringResource(R.string.link_allow)) }
            }
            state is ShareState.Asking -> {
                val question = state.question
                var ready by androidx.compose.runtime.remember(question) { mutableStateOf(false) }
                LaunchedEffect(question) { delay(BrowserShare.READING_MS); ready = true }
                Heading(stringResource(R.string.share_ask_title, question.computer))
                Body(stringResource(if (share.all) R.string.share_ask_all else R.string.share_ask_note))
                LinkCode(question.code, Modifier.padding(vertical = 20.dp).testTag("browser-share-code"))
                CodeAnswers("browser-share", ready) { share.answer(question, it) }
            }
            state is ShareState.Blocked -> { Heading(stringResource(R.string.link_blocked_title)); Body(stringResource(R.string.share_blocked_body)) }
            state is ShareState.Failed -> { Heading(stringResource(R.string.share_title)); Body(stringResource(R.string.share_failed)) }
            else -> {
                val watching = state as? ShareState.Watching
                if (watching == null) TwoDevices()
                Heading(if (watching != null) stringResource(R.string.share_watching, watching.browser) else if (share.all) FOLIO_DROP else stringResource(R.string.share_title))
                if (watching == null && share.all) Body(stringResource(R.string.share_drop_lead))
                val address = share.address
                if (address == null) { if (share.running) Body(stringResource(R.string.link_no_network)) }
                else if (watching == null) Column(Modifier.padding(top = 20.dp, bottom = 8.dp), Arrangement.spacedBy(16.dp)) {
                    var step = 1
                    ShareStep(step++, stringResource(R.string.share_step_wifi))
                    ShareStep(step++, stringResource(R.string.share_step_open)) { Address(if (share.offline) share.offlineAddress.orEmpty() else "folio.allient.io/view", "browser-share-site") }
                    if (!share.offline) ShareStep(step++, stringResource(R.string.share_step_type)) { Address(address, "browser-share-address") }
                    ShareStep(step, stringResource(R.string.share_step_code, stringResource(R.string.link_yes)))
                }
                if (share.canChooseAll) Choice(stringResource(R.string.share_all), stringResource(R.string.share_all_detail), share.all, "browser-share-all", share::changeAll)
                if (state !is ShareState.Watching) Choice(stringResource(R.string.share_offline), stringResource(R.string.share_offline_detail), share.offline, "browser-share-offline", share::changeOffline)
            }
        }
        if (state !is ShareState.Asking) Row(Modifier.padding(top = 16.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            if (state is ShareState.Watching) TextButton(share::stop, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.share_stop)) }
            TextButton(share::dismiss, Modifier.heightIn(min = 48.dp).testTag("browser-share-close")) { Text(stringResource(R.string.share_close)) }
        }
    }
}
