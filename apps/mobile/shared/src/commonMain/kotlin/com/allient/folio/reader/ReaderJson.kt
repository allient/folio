package com.allient.folio.reader

import com.allient.folio.JArray
import com.allient.folio.JObject
import com.allient.folio.JsonWriter

/**
 * The reader's books and annotations as JSON: the rows of `knotes-reader.db` and the reader part of `library.json`, the
 * same bytes on every platform (`org.json` spelling, keys in the order written). The reader backup signature is made
 * from them, so `ReaderJsonTest` compares this with the `org.json` code it replaced.
 */
object ReaderJson {
    /** A book as the reader database stores it. */
    fun document(d: ReaderDocument): String = book(d, backup = false).out.toString()

    /** A book as `library.json` stores it, without its annotations: no file paths. */
    fun backupDocument(d: ReaderDocument): String = book(d, backup = true).endObject().out.toString()

    /** A backed-up book up to and including `"annotations":[`, left open for its annotations. */
    fun bookStart(d: ReaderDocument): String = book(d, backup = true).name("annotations").beginArray().out.toString()

    fun annotation(a: ReaderAnnotation): String = JsonWriter(StringBuilder()).beginObject()
        .field("id", a.id).field("documentId", a.documentId).field("kind", a.kind.name).field("anchor", a.anchor)
        .field("quote", a.quote).field("note", a.note).field("color", a.color).field("createdAt", a.createdAt).field("updatedAt", a.updatedAt)
        .endObject().out.toString()

    private fun book(d: ReaderDocument, backup: Boolean): JsonWriter {
        val json = JsonWriter(StringBuilder()).beginObject()
            .field("id", d.id).field("title", d.title).field("author", d.author).field("format", d.format)
            .field("path", if (backup) "" else d.path)
            .name("cover").beginObject().field("path", if (backup) "" else d.coverPath).endObject()
            .field("hash", d.contentHash).field("pageCount", d.pageCount).field("locator", d.locator).field("progress", d.progress)
            .field("openedAt", d.openedAt).field("sourceUri", d.sourceUri)
        // org.json's put(key, null) removes the key, so an unfiled book has no folderId.
        d.folderId?.let { json.field("folderId", it) }
        json.field("favorite", d.favorite).field("createdAt", d.createdAt).field("deletedAt", d.deletedAt)
        // Written only when set, so the backup signature of every other book stays as it was.
        if (d.pageOrder.isNotEmpty()) { json.name("pageOrder").beginArray(); d.pageOrder.forEach(json::number); json.endArray() }
        return if (backup) json else json.endObject()
    }

    /**
     * The reader's part of `library.json` in pieces, one book or annotation at a time, the text `JSONObject.toString` gave
     * for the whole of it: [forEachAnnotation] hands over the annotations of the book with that id.
     */
    fun writeLibrary(books: List<ReaderDocument>, forEachAnnotation: (String, (ReaderAnnotation) -> Unit) -> Unit, emit: (ReaderPart, String) -> Unit) {
        emit(ReaderPart.STRUCTURE, "{\"version\":2,\"documents\":[")
        books.forEachIndexed { index, book ->
            if (index > 0) emit(ReaderPart.STRUCTURE, ",")
            emit(ReaderPart.BOOK, bookStart(book))
            var count = 0
            forEachAnnotation(book.id) {
                if (count++ > 0) emit(ReaderPart.STRUCTURE, ",")
                emit(ReaderPart.ANNOTATION, annotation(it))
            }
            emit(ReaderPart.STRUCTURE, "]}")
        }
        emit(ReaderPart.STRUCTURE, "]}")
    }

    fun readDocument(j: JObject) = ReaderDocument(
        j.getString("id"), j.getString("title"), j.optString("author"), j.getString("format"), j.optString("path"),
        j.optObject("cover")?.optString("path").orEmpty(), j.getString("hash"), j.optInt("pageCount"), j.optString("locator"),
        j.optDouble("progress", 0.0), j.optLong("openedAt"), j.optString("sourceUri"), j.optString("folderId").takeIf { it.isNotBlank() },
        j.optBoolean("favorite", false), j.optLong("createdAt", 0).coerceAtLeast(0), j.optLong("deletedAt", 0).coerceAtLeast(0),
        j.optArray("pageOrder")?.let { order -> ReadingOrder(order.length, List(order.length) { order.optInt(it, -1) }).stored }.orEmpty(),
    )

    fun readAnnotation(j: JObject) = ReaderAnnotation(
        j.getString("id"), j.getString("documentId"), AnnotationKind.valueOf(j.getString("kind")), j.getString("anchor"),
        j.optString("quote"), j.optString("note"), j.getInt("color"), j.getLong("createdAt"), j.getLong("updatedAt"),
    )
}

/** Which part of the reader's backup JSON a piece of text is. */
enum class ReaderPart { STRUCTURE, BOOK, ANNOTATION }
