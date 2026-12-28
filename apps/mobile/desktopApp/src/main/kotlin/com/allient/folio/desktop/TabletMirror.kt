package com.allient.folio.desktop

import com.allient.folio.BackupLimits
import com.allient.folio.BackupSizes
import com.allient.folio.BookMarks
import com.allient.folio.FeedHead
import com.allient.folio.FeedLive
import com.allient.folio.FeedNews
import com.allient.folio.FeedOutline
import com.allient.folio.LibraryFeed
import com.allient.folio.Suggestion
import com.allient.folio.SuggestionAnswer
import com.allient.folio.SuggestionEnd
import com.allient.folio.link.LinkAsk
import com.allient.folio.link.LinkBlob
import com.allient.folio.link.LinkCall
import com.allient.folio.link.LinkReply
import java.io.File
import java.io.IOException
import java.util.ArrayDeque

/** What the [TabletMirror] tells while it runs, from its own thread. */
internal interface MirrorListener {
    /** Something changed. [fraction] is how much of the notes is here, 1 once all are. */
    fun updated(library: OpenLibrary, fraction: Float)
    /** Pages that were drawn without a picture have it now. */
    fun completed()
    /** The tablet is there and has nothing new: the notes here are those of now. */
    fun current()
    fun live(note: String?, page: String?)
    /** The answer to the file sent last. */
    fun uploaded(result: Int)
    /** What became of a [Suggestion], also that the person is being [asked][SuggestionEnd.Asked]. */
    fun suggested(id: String, end: SuggestionEnd)
    /** All notes of now are kept on this computer. */
    fun saved()
    /** They can't be kept, as on a full disk; what was kept before stays as it was. */
    fun notKept()
}

/**
 * Keeps [library] the same as the notes of a tablet while [call] lasts. The tablet says what there is; what is neither shown
 * nor in [kept] is asked for, the open note first. A note changes at once, when all of it is here. For one thread.
 */
internal class TabletMirror(private val call: LinkCall, name: String, private var library: OpenLibrary, private var kept: KeptNotes?, private val listener: MirrorListener, private val clock: () -> Long = System::currentTimeMillis) {
    private class Building(val outline: FeedOutline, val pages: HashMap<String, MirroredPage>) {
        var failed = false
        /** What pages that are shown already do without. */
        val lacking = hashSetOf<String>()
        /** The pictures and fonts of its pages, and its cover. */
        val files get() = pages.values.flatMap { it.files } + listOfNotNull(outline.cover)
    }
    /** [note] is null for what belongs to none. */
    private sealed interface Want { val note: String? }
    private class WantPage(override val note: String, val id: String, val name: String) : Want
    private class WantFile(override val note: String, val name: String) : Want
    private class WantBook(val id: String, val name: String) : Want { override val note = null }
    private object Withdrawn : Want { override val note = null }
    private class Suggested(val id: String) : Want { override val note = null }

    private var shown = library.mirrored!!.let { Mirrored(name, it.head, it.notes) }
    private val notes = shown.notes.associateByTo(LinkedHashMap()) { it.outline.note.id }
    private val building = LinkedHashMap<String, Building>()
    private val wanted = ArrayDeque<Want>()
    /** Asked for and not answered yet, in that order. Its own lock: suggestions are sent from another thread. */
    private val asked = ArrayDeque<Want>()
    /** What is marked in the books, by the name of that content. */
    private val books = HashMap<String, BookMarks>()
    /** Books that are wanted or asked for. */
    private val booksOnWay = hashSetOf<String>()
    private var versions = kept?.versions().orEmpty()
    /** Pictures that are wanted or asked for. */
    private val onWay = hashSetOf<String>()
    /** Pictures the tablet did not have when it was asked. */
    private val absent = hashSetOf<String>()
    private val here = library.media.list().orEmpty().toHashSet()
    /** Pages to keep. Written now and then: the one being written on is replaced several times a second. */
    private val unsaved = LinkedHashMap<String, ByteArray>()
    private var live: String? = null
    private var told = false; private var changed = false; private var dirty = false; private var synced = false; private var completed = false
    private var publishedAt = 0L; private var savedAt = 0L

    /** Runs until the call ends, which it always does by throwing. What is here by then is kept. */
    fun run(): Nothing {
        try {
            while (true) {
                val blob = call.next()
                if (blob != null) receive(blob)
                ask()
                val idle = wanted.isEmpty() && synchronized(asked) { asked.none { it !is Suggested && it !is Withdrawn } } && building.values.all { it.failed }
                synced = synced || told && idle
                val now = System.nanoTime() / 1_000_000
                if (blob == null && synced && idle && !changed) listener.current()
                if (changed && (idle || now - publishedAt > 250)) { publishedAt = now; publish() }
                if (unsaved.values.sumOf { it.size.toLong() } > MAX_UNSAVED) flush()
                if (dirty && told && idle && (blob == null || now - savedAt > SAVE_MS)) { savedAt = now; save() }
            }
        } finally {
            if (changed) publish()
            // Halfway, only the pieces are kept, so that the next time goes on from here.
            runCatching { if (dirty && told && building.values.all { it.failed }) save() else flush() }
        }
    }

    /** Sends a suggestion for the person to answer on the tablet; from any thread. What became of it is told to the listener. */
    fun suggest(suggestion: Suggestion) = synchronized(asked) { call.ask(LinkAsk.SUGGEST, suggestion.json()); asked += Suggested(suggestion.id) }

    /** Takes a suggestion back that may still show on the tablet, which then says how it ended; from any thread. */
    fun withdraw(id: String) = synchronized(asked) { call.ask(LinkAsk.WITHDRAW, id); asked += Withdrawn }

    private fun receive(blob: LinkBlob) {
        when (blob.kind) {
            FeedNews.HEAD -> {
                val head = FeedHead(blob.text()); val ids = head.notes.toHashSet()
                shown = Mirrored(shown.name, head)
                books(head)
                versions = versions.filter { it.note in ids }
                notes.keys.retainAll(ids); building.keys.retainAll(ids)
                wanted.removeAll { want -> (want.note != null && want.note !in ids).also { if (it && want is WantFile) onWay -= want.name } }
                // Another note may show the same picture.
                building.values.forEach(::seek)
                told = false; changed = true; dirty = true
            }
            FeedNews.NOTE -> outline(FeedOutline(blob.text()))
            FeedNews.LIVE -> FeedLive(blob.text()).let { live = it.note; listener.live(it.note, it.page) }
            FeedNews.DONE -> { told = true; changed = true }
            LinkReply.ADDED -> listener.uploaded(blob.index)
            FeedNews.SUGGESTION -> SuggestionAnswer.read(blob.text()).let { listener.suggested(it.id, it.end) }
            LinkReply.PAGE, LinkReply.FILE, LinkReply.NONE, LinkReply.BOOK, LinkReply.SUGGESTED -> {
                val want = synchronized(asked) { asked.poll() } ?: throw IOException("Bad answer")
                when {
                    want is Suggested && blob.kind == LinkReply.SUGGESTED -> listener.suggested(want.id, SuggestionEnd.at(blob.index))
                    want is WantBook && blob.kind == LinkReply.BOOK -> book(want, blob.bytes(BookMarks.MAX_BYTES))
                    want is WantPage && blob.kind == LinkReply.PAGE -> page(want, blob.bytes(BackupLimits().pageChars))
                    want is WantFile && blob.kind == LinkReply.FILE -> file(want, blob)
                    blob.kind != LinkReply.NONE -> throw IOException("Bad answer")
                    want is Withdrawn -> Unit
                    want is Suggested -> listener.suggested(want.id, SuggestionEnd.Refused)
                    // Deleted meanwhile, or it can't be read there now.
                    want is WantBook -> booksOnWay -= want.name
                    want is WantFile -> { onWay -= want.name; absent += want.name; settle() }
                    // Deleted meanwhile, or too much for the tablet: the note stays as it was here.
                    else -> building[want.note]?.let { if (it.outline.pages.any { page -> page.second == (want as WantPage).name }) it.failed = true }
                }
            }
            else -> throw IOException("Unknown news")
        }
    }

    private fun LinkBlob.text() = bytes(BackupSizes.MAX_METADATA_BYTES).decodeToString()

    private fun books(head: FeedHead) {
        val now = head.books.orEmpty()
        val names = now.mapTo(hashSetOf()) { it.second }
        books.keys.retainAll(names)
        wanted.removeAll { want -> (want is WantBook && want.name !in names).also { if (it) booksOnWay -= (want as WantBook).name } }
        for ((id, name) in now) {
            if (name in books || name in booksOnWay) continue
            val known = shown(name) ?: unsaved[name]?.let(::marks) ?: kept?.book(name)
            if (known != null) books[name] = known else { booksOnWay += name; wanted += WantBook(id, name) }
        }
    }
    private fun shown(name: String): BookMarks? = library.mirrored?.let { before -> before.head?.books?.firstOrNull { it.second == name }?.let { (id, _) -> before.books?.firstOrNull { it.id == id } } }
    private fun marks(bytes: ByteArray) = try { BookMarks(bytes.decodeToString()) } catch (_: Exception) { null }

    private fun book(want: WantBook, bytes: ByteArray) {
        booksOnWay -= want.name
        // It may have changed since it was asked for; then its new name is on the way.
        val name = LibraryFeed.pageName(bytes)
        if (shown.head?.books?.any { it.second == name } != true) return
        books[name] = marks(bytes) ?: return
        unsaved[name] = bytes; changed = true; dirty = true
    }

    private fun outline(outline: FeedOutline) {
        val id = outline.note.id
        if (shown.head?.notes?.contains(id) != true) return
        val known = HashMap<String, MirroredPage>()
        notes[id]?.pages?.let(known::putAll); building[id]?.pages?.let(known::putAll)
        val next = Building(outline, HashMap())
        building[id] = next
        // What was missing may be there by now, as after a note came back from Trash.
        absent.clear()
        wanted.removeAll { it.note == id && it is WantPage }
        val missing = outline.pages.filter { (_, name) ->
            known[name]?.let { page ->
                next.pages[name] = page; page.files.filterTo(next.lacking) { it !in here }
                return@filter false
            }
            val bytes = unsaved[name] ?: kept?.page(name) ?: return@filter true
            !read(next, name, bytes)
        }
        want(missing.map { WantPage(id, it.first, it.second) })
        building.values.forEach(::seek)
        settle()
    }

    /** The note on the tablet's screen does not wait for the others. */
    private fun want(next: List<Want>) { if (next.firstOrNull()?.note == live) next.asReversed().forEach(wanted::addFirst) else wanted += next }

    private fun read(note: Building, name: String, bytes: ByteArray): Boolean {
        val files = hashSetOf<String>()
        val page = try { note.outline.page(bytes, library.media.path) { files += it } } catch (_: Exception) { return false }
        note.pages[name] = MirroredPage(page, files)
        seek(note)
        return true
    }

    /** Asks for the pictures and fonts of [note] that are neither here nor on their way. */
    private fun seek(note: Building) = want(note.files.filter { !has(it) && onWay.add(it) }.map { WantFile(note.outline.note.id, it) })

    private fun has(file: String): Boolean = file in here || file in absent || (kept?.restoreFile(file, File(library.media, file)) == true).also { if (it) here += file }

    private fun page(want: WantPage, bytes: ByteArray) {
        // It may have changed since it was asked for; then its new outline is on the way.
        val name = LibraryFeed.pageName(bytes)
        val note = building[want.note] ?: return
        if (read(note, name, bytes)) unsaved[name] = bytes else note.failed = true
        settle()
    }

    private fun file(want: WantFile, blob: LinkBlob) {
        val target = File(library.media, want.name); val part = File(target.path + ".part")
        try { blob.save(part, BackupSizes.MAX_ASSET_BYTES); if (!part.renameTo(target)) throw IOException("No room") } finally { part.delete() }
        here += want.name; onWay -= want.name
        keeping { it.putFile(want.name, target) }
        settle()
    }

    /** Shows the notes that are whole now. */
    private fun settle() {
        val ready = building.values.filter { note -> note.outline.pages.all { (_, name) -> name in note.pages } && note.files.all { it in here || it in absent } }
        for (note in ready) {
            val id = note.outline.note.id
            building -= id
            notes[id]?.let { before -> if (before.outline.pages != note.outline.pages || before.outline.note.title != note.outline.note.title) version(before) }
            notes[id] = MirroredNote(note.outline, note.outline.pages.associate { (_, name) -> name to note.pages.getValue(name) }, library.media)
            changed = true; dirty = true; completed = completed || note.lacking.any(here::contains)
        }
    }

    /** Remembers [before], which is about to be replaced. Its pages are here already, under their names; only its outline is new. */
    private fun version(before: MirroredNote) {
        if (kept == null) return
        val id = before.outline.note.id; val now = clock()
        val bytes = before.outline.text.encodeToByteArray(); val name = LibraryFeed.pageName(bytes)
        val last = versions.lastOrNull { it.note == id }
        // A clock that was set back does not stop it for long.
        if (last != null && (last.outline == name || now - last.at in 0 until VERSION_MS)) return
        unsaved[name] = bytes
        val note = before.notebook
        val more = versions + KeptVersion(id, now, note.updatedAt, note.title, note.pages.size, name, before.names.distinct())
        val old = more.filter { it.note == id }.dropLast(MAX_VERSIONS).toSet()
        versions = more.filter { it !in old }
    }

    private fun ask() = synchronized(asked) {
        while (asked.size < MAX_ASKED) {
            val want = wanted.poll() ?: break
            when (want) {
                is WantPage -> call.ask(LinkAsk.PAGE, "${want.note}\n${want.id}")
                is WantFile -> call.ask(LinkAsk.FILE, want.name)
                is WantBook -> call.ask(LinkAsk.BOOK, want.id)
                is Suggested, is Withdrawn -> Unit
            }
            asked += want
        }
    }

    private fun publish() {
        changed = false
        shown = now()
        library = library.updated(shown)
        val all = shown.head?.notes?.size ?: 0
        listener.updated(library, if (synced) 1f else if (all == 0) 0f else (all - building.size).coerceAtMost(notes.size) / all.toFloat())
        if (completed) { completed = false; listener.completed() }
    }

    private fun now() = Mirrored(shown.name, shown.head, notes.values.toList(), books.toMap())

    private fun flush() {
        val used = needed().also { all -> versions.forEach { all += it.names; all += it.outline } }
        keeping { kept -> unsaved.forEach { (name, bytes) -> if (name in used) kept.putPage(name, bytes) } }
        unsaved.clear()
    }

    /** After a failure nothing more is kept in this call: an index would name what is not there. The next call goes on from the old one. */
    private fun keeping(work: (KeptNotes) -> Unit) {
        try { work(kept ?: return) } catch (_: IOException) { kept = null; listener.notKept() }
    }

    /** What the notes and books of now are made of, also those on their way. */
    private fun needed() = notes.values.flatMapTo(hashSetOf()) { it.names }.also { all -> building.values.forEach { note -> note.outline.pages.mapTo(all) { it.second }; all += note.files }
        shown.head?.books?.mapTo(all) { it.second } }

    private fun save() {
        flush(); dirty = false
        keeping { versions = it.save(now(), needed(), versions); listener.saved() }
    }

    private companion object { const val MAX_ASKED = 6; const val MAX_UNSAVED = 8L * 1024 * 1024; const val SAVE_MS = 3_000L
        /** A note's versions are at least this far apart, and there are at most [MAX_VERSIONS] of it. */
        const val VERSION_MS = 10 * 60_000L; const val MAX_VERSIONS = 20 }
}
