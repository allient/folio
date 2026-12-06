package com.allient.folio

import android.content.Context
import java.io.File
import java.util.UUID

/**
 * The user's own page templates for the New note sheet: pictures (a photo, an image, one PDF page) kept in
 * `files/media/custom-templates`, inside the media folder so thumbnails can load them. A note never shares the file: it
 * gets its own copy ([copyFor]) on the locked "Page" layer, as for a template chosen in the editor, so deleting a
 * template here never changes a note. Nothing is stored in the notebook format and nothing leaves the device.
 * The library is not part of backups; the copies inside notes are.
 */
internal class CustomTemplates(private val context: Context, private val files: NotebookFiles) {
    private val media get() = File(context.filesDir, "media")
    private val directory get() = File(media, "custom-templates")

    /** Newest first. */
    fun list(): List<File> = directory.listFiles().orEmpty().filter { it.isFile }
        .sortedWith(compareByDescending<File> { it.lastModified() }.thenByDescending { it.name })

    /**
     * Keeps the image, or page [pdfPage] (0-based) of the PDF, at [uri] as a template. The file goes through the same
     * checks and limits as choosing a template in the editor; one that is refused, or cannot be stored, leaves nothing
     * behind. Adds are serialized. Blocking.
     */
    fun add(uri: android.net.Uri, pdfPage: Int = 0): File = synchronized(LOCK) {
        requireUser(list().size < MAX, R.string.error_custom_template_limit, MAX) { "At most $MAX own templates." }
        val picture = File(files.importTemplate(uri, 0f, pdfPage).path)
        val target = File(directory, "${UUID.randomUUID()}.${picture.extension.lowercase().ifBlank { "png" }}")
        try {
            check(directory.isDirectory || directory.mkdirs()) { "Cannot create the template folder." }
            if (!picture.renameTo(target)) { picture.copyTo(target); picture.delete() }
            target
        } catch (error: Throwable) { picture.delete(); target.delete(); throw error }
    }

    /** Deletes the template called [name] (a file name, never a path); false when there is none. */
    fun delete(name: String): Boolean = find(name)?.delete() == true

    fun find(name: String): File? {
        val file = File(directory, name)
        return file.takeIf { it.name == name && it.isFile && it.parentFile?.canonicalPath == directory.canonicalPath }
    }

    /** [template] as the page's picture while it is previewed: the library file itself. */
    fun fit(template: File, pageAspect: Float): InkImage = files.fitPicture(template.path, pageAspect)

    /** A fresh copy of [template] in the media folder, as the picture of a new note's first page. Blocking. */
    fun copyFor(template: File, pageAspect: Float): InkImage {
        media.mkdirs()
        val copy = File(media, "${UUID.randomUUID()}.${template.extension.ifBlank { "png" }}")
        try { template.copyTo(copy); return files.fitPicture(copy.path, pageAspect) }
        catch (error: Throwable) { copy.delete(); throw error }
    }

    companion object {
        const val MAX = 24
        /** One add at a time, so the limit holds however many are started together. */
        private val LOCK = Any()
    }
}
