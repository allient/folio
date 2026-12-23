package com.allient.folio

/** Why a library file was refused; the platform turns it into the message the person sees. */
enum class LibraryProblem { TOO_LARGE, DAMAGED }

/** Sizes in characters: everything held together, one book's own fields and one annotation. */
class LibraryLimits(val metadataChars: Long, val bookChars: Long, val annotationChars: Long)

/**
 * Reads `library.json` of any size without holding it: [readIndex] gives everything but the reader's annotations, and
 * [readAnnotations] then hands those over one at a time. [fail] throws the platform's error for a [LibraryProblem].
 * The pull parser reads ahead in blocks, so each limit holds to within a few thousand characters.
 */
class LibraryJsonReader(private val limits: LibraryLimits, private val fail: (LibraryProblem, String) -> Nothing) {
    private val values = NotebookJsonReader()

    private fun require(condition: Boolean, problem: LibraryProblem, message: String) { if (!condition) fail(problem, message) }

    /** The library object as before, except that the books under "reader" have no "annotations". */
    fun readIndex(open: () -> CharSource): JObject {
        val library = JObject()
        val input = BudgetedSource(open(), limits.metadataChars + SLACK) { fail(LibraryProblem.TOO_LARGE, "Notebook data exceeds the size limit.") }
        try {
            val reader = JsonPull(input)
            reader.eachKey { key ->
                requireOnce(library, key)
                if (key == "reader" && reader.peek() == JsonToken.BEGIN_OBJECT) library.put(key, readReader(reader, input))
                else library.put(key, values.readValue(reader, -1))
            }
            // Read to the end, so a cut or oversized stream is noticed.
            input.remaining = Long.MAX_VALUE
            input.drain()
        } finally { input.close() }
        // The budget above stops hostile data while it is read; this is the exact limit, on what is now held.
        require(library.toString().length <= limits.metadataChars, LibraryProblem.TOO_LARGE, "Library data exceeds the metadata limit.")
        return library
    }

    private fun readReader(reader: JsonPull, input: BudgetedSource): JObject {
        val result = JObject()
        reader.eachKey { key ->
            requireOnce(result, key)
            if (key != "documents") result.put(key, values.readValue(reader, -1))
            else {
                val books = JArray()
                reader.beginArray()
                while (reader.hasNext()) books.put(readBook(reader, input))
                reader.endArray()
                result.put(key, books)
            }
        }
        return result
    }

    private fun readBook(reader: JsonPull, input: BudgetedSource): JObject {
        val book = JObject()
        val start = input.remaining
        var annotations = false
        reader.eachKey { key ->
            requireOnce(book, key)
            if (key != "annotations") book.put(key, values.readValue(reader, -1))
            else {
                require(!annotations, LibraryProblem.DAMAGED, "Duplicate annotations in library data.")
                annotations = true
                // Skipped one by one, each within its own limit and outside the book's and the library's.
                val left = input.remaining
                reader.beginArray()
                while (true) {
                    input.remaining = limits.annotationChars
                    if (!reader.hasNext()) break
                    reader.skipValue()
                }
                reader.endArray()
                input.remaining = left
            }
        }
        require(annotations, LibraryProblem.DAMAGED, "A reader book has no annotation list.")
        require(start - input.remaining <= limits.bookChars + SLACK, LibraryProblem.TOO_LARGE, "A reader book's details exceed the limit.")
        return book
    }

    /** Every annotation with the position of its book, in the order of the file. Call [readIndex] first: it checks the rest. */
    fun readAnnotations(open: () -> CharSource, action: (Int, JObject) -> Unit) {
        val input = BudgetedSource(open(), Long.MAX_VALUE) { fail(LibraryProblem.TOO_LARGE, "Notebook data exceeds the size limit.") }
        try {
            val reader = JsonPull(input)
            reader.eachKey { key ->
                if (key != "reader" || reader.peek() != JsonToken.BEGIN_OBJECT) reader.skipValue()
                else reader.eachKey { readerKey ->
                    if (readerKey != "documents") reader.skipValue()
                    else {
                        var book = 0
                        reader.beginArray()
                        while (reader.hasNext()) {
                            reader.eachKey { bookKey ->
                                if (bookKey != "annotations") reader.skipValue()
                                else {
                                    reader.beginArray()
                                    while (true) {
                                        input.remaining = limits.annotationChars
                                        if (!reader.hasNext()) break
                                        require(reader.peek() == JsonToken.BEGIN_OBJECT, LibraryProblem.DAMAGED, "Invalid annotation in library data.")
                                        action(book, values.readValue(reader, -1) as JObject)
                                    }
                                    input.remaining = Long.MAX_VALUE
                                    reader.endArray()
                                }
                            }
                            book++
                        }
                        reader.endArray()
                    }
                }
            }
        } finally { input.close() }
    }

    private inline fun JsonPull.eachKey(action: (String) -> Unit) {
        beginObject()
        while (hasNext()) action(nextName())
        endObject()
    }

    private fun requireOnce(target: JObject, key: String) = require(!target.has(key), LibraryProblem.DAMAGED, "Duplicate field in library data.")

    private companion object { const val SLACK = 64L * 1024 }
}
