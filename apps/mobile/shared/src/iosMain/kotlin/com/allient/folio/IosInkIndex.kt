package com.allient.folio

/** The handwriting read from each notebook, kept by the native app, which has the recognizer. */
interface IosInkIndex {
    fun text(noteId: String): String
    /** [listener] runs whenever a notebook's text changes, until it is replaced. */
    fun observe(listener: () -> Unit)
    /** Reads the pages that changed when [enabled]; deletes everything read when not. */
    fun update(enabled: Boolean)
}
