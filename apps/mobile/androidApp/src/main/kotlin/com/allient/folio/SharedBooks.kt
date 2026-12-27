package com.allient.folio

import android.content.Context
import com.allient.folio.reader.ReaderDocument
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * What is marked in the books, for a connected computer: tells [told], from its own thread, when it is known and again after it
 * changed. Only the books that changed are read again, once the person paused, and more ink on a page that has some changes nothing.
 */
internal class SharedBooks(context: Context, private val told: (List<SharedBook>) -> Unit) : ReaderWatcher, AutoCloseable {
    private class Known(val about: List<Any>, val name: String)

    private val store = ReaderStore(context)
    private val worker = Executors.newSingleThreadScheduledExecutor()
    /** For [worker] only. */
    private val known = HashMap<String, Known>()
    private val ink = ConcurrentHashMap<String, Set<Int>>()
    private val changed = hashSetOf<String>()
    private var next: ScheduledFuture<*>? = null
    @Volatile private var closed = false

    init { ReaderStore.watchers += this; later(0) }

    override fun changed(book: String, marks: Boolean, inkPage: Int) {
        if (inkPage >= 0 && ink[book]?.contains(inkPage) == true) return
        if (marks) synchronized(changed) { changed += book }
        later(PAUSE_MS)
    }

    private fun later(delay: Long) = synchronized(changed) {
        if (closed) return@synchronized
        next?.cancel(false); next = worker.schedule(::read, delay, TimeUnit.MILLISECONDS)
    }

    private fun read() {
        val again = synchronized(changed) { changed.toSet().also { changed.clear() } }
        // From here on a new stroke counts again, or one written while this reads would be missed.
        again.forEach(ink::remove)
        try {
            val books = store.documents().filter { it.deletedAt == 0L }.take(MAX_BOOKS)
            known.keys.retainAll(books.mapTo(hashSetOf()) { it.id })
            told(books.mapNotNull { book ->
                val about = listOf(book.title, book.author, book.format, book.pageCount)
                val now = known[book.id]?.takeIf { it.about == about && book.id !in again }
                    ?: marks(book)?.let { Known(about, LibraryFeed.pageName(it.toByteArray())) }?.also { known[book.id] = it }
                now?.let { SharedBook(book.id, it.name) { marks(book) } }
            })
        } catch (error: Exception) { failed(error) } catch (error: OutOfMemoryError) { failed(error) }
    }

    private fun marks(book: ReaderDocument): String? = if (closed) null else try {
        val pages = sortedSetOf<Int>()
        BookMarks.write(book, pages) { store.marks(book.id, pages, it) }.also { ink[book.id] = pages.toSet() }
    } catch (error: Exception) { failed(error); null } catch (error: OutOfMemoryError) { failed(error); null }

    private fun failed(error: Throwable) { if (!closed) AppAnalytics.recordFailure(error, "computer_link_books") }

    override fun close() {
        ReaderStore.watchers -= this
        synchronized(changed) { closed = true; next?.cancel(false); worker.execute(store::close); worker.shutdown() }
    }

    private companion object { const val PAUSE_MS = 2_000L; const val MAX_BOOKS = 2_000 }
}
