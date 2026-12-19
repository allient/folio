package com.allient.folio

/**
 * Reads `library.json` of any size without holding it (the reader is the shared [LibraryJsonReader]): [readIndex] gives
 * everything but the reader's annotations, and [readAnnotations] then hands those over one at a time. Everything held
 * together may take `metadataBytes`, one book's own fields `bookChars` and one annotation `annotationChars`.
 */
internal object LibraryJson {
    private fun reader(limits: BackupLimits) = LibraryJsonReader(LibraryLimits(limits.metadataBytes, limits.bookChars, limits.annotationChars)) { problem, message ->
        requireUser(false, if (problem == LibraryProblem.TOO_LARGE) R.string.error_backup_data_too_large else R.string.error_backup_damaged) { message }
        throw IllegalStateException(message)
    }

    /** The library object as before, except that the books under "reader" have no "annotations". */
    fun readIndex(open: () -> java.io.Reader, limits: BackupLimits): JObject = reader(limits).readIndex { open().asCharSource() }

    /** Every annotation with the position of its book, in the order of the file. Call [readIndex] first: it checks the rest. */
    fun readAnnotations(open: () -> java.io.Reader, limits: BackupLimits, action: (Int, JObject) -> Unit) =
        reader(limits).readAnnotations({ open().asCharSource() }, action)
}
