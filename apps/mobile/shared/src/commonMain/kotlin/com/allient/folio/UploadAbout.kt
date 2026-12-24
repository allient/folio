package com.allient.folio

/**
 * What another device says about a file it uploads, as JSON: its [name], what it becomes ([how]: "book", "notebook" with the look of the
 * file, "editable" with its text, or "folio") and the [folder] it goes in. The web app writes the same in `sendFile` (packages/viewer).
 */
fun uploadAbout(name: String, how: String, folder: String?): String = StringBuilder().also { out ->
    JsonWriter(out).beginObject().field("name", name).field("as", how).apply { if (folder != null) field("folder", folder) }.endObject()
}.toString()
