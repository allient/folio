package com.allient.folio

import android.util.JsonReader
import android.util.JsonToken
import org.json.JSONArray
import org.json.JSONObject

/**
 * The android.util.JsonReader `library.json` reader that `LibraryJsonReader` replaced, frozen as the reference.
 * Reads `library.json` of any size without holding it: [readIndex] gives everything but the reader's annotations, and
 * [readAnnotations] then hands those over one at a time. Everything held together may take `metadataBytes`, one book's own
 * fields `bookChars` and one annotation `annotationChars`.
 */
internal object LegacyLibraryJson {
    private const val SLACK = 64L * 1024

    /** The library object as before, except that the books under "reader" have no "annotations". */
    fun readIndex(open: () -> java.io.Reader, limits: BackupLimits): JSONObject {
        val library = JSONObject()
        LegacyNotebookReader.BudgetReader(open(), limits.metadataBytes + SLACK).use { input ->
            val reader = JsonReader(input).apply { isLenient = true }
            reader.eachKey { key ->
                requireOnce(library, key)
                if (key == "reader" && reader.peek() == JsonToken.BEGIN_OBJECT) library.put(key, readReader(reader, input, limits))
                else library.put(key, LegacyNotebookReader.readJsonValue(reader, -1))
            }
            // Read to the end, so a cut or oversized stream is noticed.
            input.remaining = Long.MAX_VALUE
            input.drain()
        }
        // The budget above stops hostile data while it is read; this is the exact limit, on what is now held.
        requireUser(library.toString().length <= limits.metadataBytes, R.string.error_backup_data_too_large) { "Library data exceeds the metadata limit." }
        return library
    }

    private fun readReader(reader: JsonReader, input: LegacyNotebookReader.BudgetReader, limits: BackupLimits): JSONObject {
        val result = JSONObject()
        reader.eachKey { key ->
            requireOnce(result, key)
            if (key != "documents") result.put(key, LegacyNotebookReader.readJsonValue(reader, -1))
            else {
                val books = JSONArray()
                reader.beginArray()
                while (reader.hasNext()) books.put(readBook(reader, input, limits))
                reader.endArray()
                result.put(key, books)
            }
        }
        return result
    }

    private fun readBook(reader: JsonReader, input: LegacyNotebookReader.BudgetReader, limits: BackupLimits): JSONObject {
        val book = JSONObject()
        val start = input.remaining
        var annotations = false
        reader.eachKey { key ->
            requireOnce(book, key)
            if (key != "annotations") book.put(key, LegacyNotebookReader.readJsonValue(reader, -1))
            else {
                requireUser(!annotations, R.string.error_backup_damaged) { "Duplicate annotations in library data." }
                annotations = true
                // Skipped one by one, each within its own limit (the parser holds a whole string while skipping it) and
                // outside the book's and the library's.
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
        requireUser(annotations, R.string.error_backup_damaged) { "A reader book has no annotation list." }
        requireUser(start - input.remaining <= limits.bookChars + SLACK, R.string.error_backup_data_too_large) { "A reader book's details exceed the limit." }
        return book
    }

    /** Every annotation with the position of its book, in the order of the file. Call [readIndex] first: it checks the rest. */
    fun readAnnotations(open: () -> java.io.Reader, limits: BackupLimits, action: (Int, JSONObject) -> Unit) {
        LegacyNotebookReader.BudgetReader(open(), Long.MAX_VALUE).use { input ->
            val reader = JsonReader(input).apply { isLenient = true }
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
                                        requireUser(reader.peek() == JsonToken.BEGIN_OBJECT, R.string.error_backup_damaged) { "Invalid annotation in library data." }
                                        action(book, LegacyNotebookReader.readJsonValue(reader, -1) as JSONObject)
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
        }
    }

    private inline fun JsonReader.eachKey(action: (String) -> Unit) {
        beginObject()
        while (hasNext()) action(nextName())
        endObject()
    }

    private fun requireOnce(target: JSONObject, key: String) =
        requireUser(!target.has(key), R.string.error_backup_damaged) { "Duplicate field in library data." }
}
