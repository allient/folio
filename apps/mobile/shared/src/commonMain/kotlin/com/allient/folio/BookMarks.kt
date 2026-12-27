package com.allient.folio

import com.allient.folio.reader.AnnotationKind
import com.allient.folio.reader.ReaderAnnotation
import com.allient.folio.reader.ReaderDocument

/**
 * A book as a computer is told about it: its name and what the person marked in it, never the file and never the points of
 * the ink. [name] stands for its content, as a page's does ([LibraryFeed.pageName] of [text]); [text] makes that content
 * again when it is asked for, so that a whole shelf is not held in memory.
 */
class SharedBook(val id: String, val name: String, val text: () -> String?)

/** One mark of a book, as it was received. [page] counts from 1 and is 0 in an EPUB, which has [chapter] and [position]. */
class BookMark(val kind: String, val quote: String, val note: String, val page: Int, val chapter: String, val position: Int, val at: Long, val cut: Boolean)

/** What [write] wrote, as it was received. */
class BookMarks(text: String) {
    val id: String; val title: String; val author: String; val format: String; val pages: Int
    /** In the order of the book. */
    val marks: List<BookMark>
    /** The pages the person wrote on, from 1. */
    val ink: List<Int>
    /** There are more marks than were sent. */
    val more: Boolean

    init {
        val json = NotebookJsonReader().metadata(text)
        id = json.getString("id"); title = json.optString("title"); author = json.optString("author"); format = json.optString("format"); pages = json.optInt("pages")
        marks = json.optArray("marks")?.let { all -> List(all.length) { at -> all.getObject(at).run {
            BookMark(getString("kind"), optString("quote"), optString("note"), optInt("page"), optString("chapter"), optInt("position"), optLong("at"), optBoolean("cut"))
        } } }.orEmpty().sortedWith(compareBy({ it.page }, { it.position }))
        ink = json.optArray("ink")?.let { all -> List(all.length) { all.optInt(it) } }.orEmpty()
        more = json.optBoolean("more")
    }

    companion object {
        /** The longest quote or note of one mark. */
        const val MAX_TEXT = 8_000
        const val MAX_MARKS = 5_000
        /** Quotes and notes of one book together. */
        const val MAX_ALL = 2_000_000
        /** More than [write] makes, in bytes. */
        const val MAX_BYTES = 32L * 1024 * 1024

        /** [forEachMark] hands over the marks one at a time, without ink; [ink] has the pages with ink, from 0. */
        fun write(book: ReaderDocument, ink: Collection<Int>, forEachMark: ((ReaderAnnotation) -> Unit) -> Unit): String {
            val json = JsonWriter(StringBuilder()).beginObject().field("id", book.id).field("title", book.title.take(MAX_TEXT)).field("author", book.author.take(MAX_TEXT))
                .field("format", book.format).field("pages", book.pageCount).name("marks").beginArray()
            var count = 0; var room = MAX_ALL; var more = false
            forEachMark { mark ->
                if (mark.kind == AnnotationKind.INK) return@forEachMark
                if (count == MAX_MARKS || room <= 0) { more = true; return@forEachMark }
                count++
                fun fit(text: String) = text.take(minOf(MAX_TEXT, room)).also { room -= it.length }
                val quote = fit(mark.quote); val note = fit(mark.note)
                json.beginObject().field("kind", mark.kind.name.lowercase())
                if (quote.isNotBlank()) json.field("quote", quote)
                if (note.isNotBlank()) json.field("note", note)
                if (mark.page >= 0) json.field("page", mark.page + 1) else place(mark.anchor)?.let { (chapter, position) ->
                    if (chapter.isNotBlank()) json.field("chapter", chapter.take(MAX_TEXT))
                    if (position > 0) json.field("position", position)
                }
                json.field("at", mark.createdAt)
                if (quote.length < mark.quote.length || note.length < mark.note.length) json.field("cut", true)
                json.endObject()
            }
            json.endArray().name("ink").beginArray()
            ink.filter { it >= 0 }.distinct().sorted().forEach { json.number(it + 1) }
            json.endArray()
            if (more) json.field("more", true)
            return json.endObject().out.toString()
        }

        /** The chapter and the position an EPUB's Readium locator names. */
        private fun place(anchor: String): Pair<String, Int>? = if (anchor.length > 200_000) null else try {
            NotebookJsonReader().metadata(anchor).let { it.optString("title") to (it.optObject("locations")?.optInt("position") ?: 0) }
        } catch (_: JsonFormatException) { null }
    }
}
