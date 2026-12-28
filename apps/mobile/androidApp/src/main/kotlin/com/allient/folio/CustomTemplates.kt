package com.allient.folio

import android.content.Context
import android.graphics.Bitmap
import java.io.File
import java.util.UUID
import kotlin.math.roundToInt

/**
 * The user's own page templates for the New note sheet: pictures (a photo, an image, one PDF page) kept in
 * `files/media/custom-templates`, inside the media folder so thumbnails can load them. A note never shares the file: it
 * gets its own copy ([copyFor]) on the locked "Page" layer, as for a template chosen in the editor, so deleting a
 * template here never changes a note. Nothing is stored in the notebook format and nothing leaves the device.
 * The library is not part of backups; the copies inside notes are. The person's own notebook covers are kept the same way in a
 * [folder] of their own ([COVERS]).
 */
internal class CustomTemplates(private val context: Context, private val files: NotebookFiles, private val folder: String = "custom-templates") {
    private val media get() = File(context.filesDir, "media")
    private val directory get() = File(media, folder)

    private val limitMessage get() = if (folder == COVERS) R.string.error_custom_cover_limit else R.string.error_custom_template_limit

    /** Newest first. */
    fun list(): List<File> = directory.listFiles().orEmpty().filter { it.isFile }
        .sortedWith(compareByDescending<File> { it.lastModified() }.thenByDescending { it.name })

    /**
     * Keeps the image, or page [pdfPage] (0-based) of the PDF, at [uri] as a template. The file goes through the same
     * checks and limits as choosing a template in the editor; one that is refused, or cannot be stored, leaves nothing
     * behind. Adds are serialized. Blocking.
     */
    fun add(uri: android.net.Uri, pdfPage: Int = 0): File = synchronized(LOCK) {
        requireUser(list().size < MAX, limitMessage, MAX) { "At most $MAX own templates." }
        val picture = File(files.importTemplate(uri, 0f, pdfPage).path)
        val target = File(directory, "${UUID.randomUUID()}.${picture.extension.lowercase().ifBlank { "png" }}")
        try {
            check(directory.isDirectory || directory.mkdirs()) { "Cannot create the template folder." }
            if (!picture.renameTo(target)) { picture.copyTo(target); picture.delete() }
            target
        } catch (error: Throwable) { picture.delete(); target.delete(); throw error }
    }

    /**
     * Copies the picture at [uri] into the media folder to be edited, with the same checks and 20 MB limit as inserting
     * an image; a file that is not a picture is refused and leaves nothing. The caller deletes the staged file with
     * [discard] once it is cropped or dropped. Blocking.
     */
    fun stage(uri: android.net.Uri): File {
        val staged = File(files.copyAttachment(uri).path)
        try { files.fitPicture(staged.path); return staged } catch (error: Throwable) { staged.delete(); throw error }
    }

    /** Deletes a staged picture and forgets its decoded copies. */
    fun discard(staged: File) { NotebookImageStore.evict(staged.path); staged.delete() }

    /**
     * Keeps the part of [staged] inside the crop (fractions of the upright picture: [left], [top], [right], [bottom]) as
     * a template that fills a whole page: 1200 x 1920 when vertical, 1920 wide in the shape of [sizeId] when
     * [landscape]. No paper shows behind it. Blocking.
     */
    fun addCropped(staged: File, left: Float, top: Float, right: Float, bottom: Float, landscape: Boolean, sizeId: String = NewNotePage.DEFAULT_SIZE): File =
        keepCropped(staged, left, top, right, bottom, if (landscape) 1920 else 1200, if (landscape) (1920 * NewNotePage.pageAspect(sizeId, true)).roundToInt() else 1920)

    /** Keeps the part of [staged] inside the crop as a notebook cover, in the shape of the book. Blocking. */
    fun addCover(staged: File, left: Float, top: Float, right: Float, bottom: Float): File = keepCropped(staged, left, top, right, bottom, COVER_WIDTH, (COVER_WIDTH * NotebookCovers.SHAPE).roundToInt())

    private fun keepCropped(staged: File, left: Float, top: Float, right: Float, bottom: Float, width: Int, height: Int): File = synchronized(LOCK) {
        requireUser(list().size < MAX, limitMessage, MAX) { "At most $MAX own templates." }
        val source = NotebookImageStore.get(staged.path, context.filesDir, true)
        requireUser(source != null, R.string.error_image_unsupported) { "This image format cannot be opened." }
        source!!
        val x = (left.coerceIn(0f, 1f) * source.width).toInt().coerceIn(0, source.width - 1)
        val y = (top.coerceIn(0f, 1f) * source.height).toInt().coerceIn(0, source.height - 1)
        val cropped = Bitmap.createBitmap(source, x, y, ((right.coerceIn(0f, 1f) * source.width).toInt() - x).coerceIn(1, source.width - x), ((bottom.coerceIn(0f, 1f) * source.height).toInt() - y).coerceIn(1, source.height - y))
        // JPEG has no transparency: draw on white, or a transparent PNG would become a black page.
        val scaled = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        scaled.eraseColor(android.graphics.Color.WHITE)
        android.graphics.Canvas(scaled).drawBitmap(cropped, null, android.graphics.Rect(0, 0, width, height), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
        val target = File(directory, "${UUID.randomUUID()}.jpg")
        try {
            check(directory.isDirectory || directory.mkdirs()) { "Cannot create the template folder." }
            target.outputStream().use { check(scaled.compress(Bitmap.CompressFormat.JPEG, 88, it)) }
            target
        } catch (error: Throwable) { target.delete(); throw error }
        finally { scaled.recycle(); if (cropped !== source) cropped.recycle() }
    }

    /** One template per page of [pages] (0-based), each a page of the PDF fitted on a white page of its own orientation; page order is kept. All or none. Blocking. */
    fun addPdfPages(session: NotebookFiles.PdfSession, pages: List<Int>): List<File> = synchronized(LOCK) {
        val chosen = pages.distinct().sorted()
        requireUser(list().size + chosen.size <= MAX, R.string.error_custom_template_limit, MAX) { "At most $MAX own templates." }
        val saved = mutableListOf<File>()
        try {
            check(directory.isDirectory || directory.mkdirs()) { "Cannot create the template folder." }
            val base = System.currentTimeMillis()
            chosen.forEachIndexed { position, index ->
                val landscape = session.isLandscape(index)
                val bitmap = session.fitted(index, if (landscape) 1920 else 1200, if (landscape) (1920 * NewNotePage.pageAspect(NewNotePage.DEFAULT_SIZE, true)).roundToInt() else 1920)
                val target = File(directory, "${UUID.randomUUID()}.png").also(saved::add)
                try { target.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) } } finally { bitmap.recycle() }
                // The pages of one import list in page order, newest first as a group.
                target.setLastModified(base + (chosen.size - 1 - position) * 1000L)
            }
            saved.toList()
        } catch (error: Throwable) { saved.forEach(File::delete); throw error }
    }

    /** How many more templates can be added before the limit. */
    fun room(): Int = (MAX - list().size).coerceAtLeast(0)

    /** Whether the picture is wider than tall (a horizontal template). */
    fun isLandscape(template: File): Boolean {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(template.path, bounds)
        val rotation = runCatching { androidx.exifinterface.media.ExifInterface(template.path).rotationDegrees }.getOrDefault(0)
        return if (rotation == 90 || rotation == 270) bounds.outHeight > bounds.outWidth else bounds.outWidth > bounds.outHeight
    }

    /** Deletes the template called [name] (a file name, never a path); false when there is none. */
    fun delete(name: String): Boolean = find(name)?.let { NotebookImageStore.evict(it.path); it.delete() } == true

    fun find(name: String): File? {
        val file = File(directory, name)
        return file.takeIf { it.name == name && it.isFile && it.parentFile?.canonicalPath == directory.canonicalPath }
    }

    /** [template] as the page's picture while it is previewed: the library file itself. */
    fun fit(template: File, pageAspect: Float): InkImage = files.fitPicture(template.path, pageAspect)

    /** A fresh copy of [template] in the media folder, as the picture of a new note's first page. Blocking. */
    fun copyFor(template: File, pageAspect: Float): InkImage {
        media.mkdirs()
        // The name keeps which template the copy came from, so the editor can show the page's own template as chosen.
        val copy = File(media, "${template.nameWithoutExtension}$SOURCE_MARK${UUID.randomUUID()}.${template.extension.ifBlank { "png" }}")
        try { template.copyTo(copy); return files.fitPicture(copy.path, pageAspect) }
        catch (error: Throwable) { copy.delete(); throw error }
    }

    /**
     * The note's own copy of [cover], so that deleting the cover here changes no note. One copy serves every note with this
     * cover: media files never change. Blocking.
     */
    fun coverCopy(cover: File): File {
        media.mkdirs()
        val copy = File(media, "${cover.nameWithoutExtension}${SOURCE_MARK}cover.${cover.extension.ifBlank { "jpg" }}")
        if (copy.isFile && copy.length() == cover.length()) return copy
        val partial = File(media, "${UUID.randomUUID()}.partial")
        try { cover.copyTo(partial); check(partial.renameTo(copy)) { "Cannot keep the cover." }; return copy } finally { partial.delete() }
    }

    /** [choice] ([NotebookCovers]) as a note keeps it: a picture of this library becomes the note's copy; anything else stays. Blocking. */
    fun noteCover(choice: String): String = NotebookCovers.ownImage(choice)?.let { path -> find(File(path).name)?.takeIf { it.path == path }?.let { NotebookCovers.OWN + coverCopy(it).path } } ?: choice

    companion object {
        const val MAX = 24
        const val COVERS = "custom-covers"
        private const val COVER_WIDTH = 1000
        private const val SOURCE_MARK = "~"

        /** Whether the picture at [path] is a note's copy of the library template called [templateName] (a new note's copy or one chosen in the editor). */
        fun isCopyOf(path: String, templateName: String): Boolean {
            val name = File(path).name
            return name.startsWith(templateName.substringBeforeLast('.') + SOURCE_MARK) || name.endsWith("_$templateName")
        }
        /** One add at a time, so the limit holds however many are started together. */
        private val LOCK = Any()
    }
}
