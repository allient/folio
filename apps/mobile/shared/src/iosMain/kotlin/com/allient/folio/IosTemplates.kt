package com.allient.folio

import com.allient.folio.home.OwnTemplateItem
import okio.FileSystem
import okio.Path.Companion.toPath

/**
 * The person's own page templates: pictures already cut to a page's shape, in `media/custom-templates` as on Android.
 * A file name ends in `-l` (horizontal page) or `-p`. A note always gets its own copy of the picture.
 */
class IosTemplates {
    private val directory = documentsPath("media") + "/custom-templates"
    private var changed: () -> Unit = {}
    fun observe(onChange: () -> Unit) { changed = onChange }

    /** Newest first. */
    fun list(): List<OwnTemplateItem> = FileSystem.SYSTEM.listOrNull(directory.toPath()).orEmpty()
        .filter { it.name.endsWith(".jpg") }
        .sortedByDescending { FileSystem.SYSTEM.metadataOrNull(it)?.lastModifiedAtMillis ?: 0 }
        .map { val id = it.name.removeSuffix(".jpg"); OwnTemplateItem(id, id.endsWith("-l")) }

    fun path(id: String): String = "$directory/$id.jpg"

    fun add(source: String, landscape: Boolean) {
        if (list().size >= 24) return
        try {
            FileSystem.SYSTEM.createDirectories(directory.toPath())
            FileSystem.SYSTEM.copy(source.toPath(), path(newId() + if (landscape) "-l" else "-p").toPath())
        } catch (_: okio.IOException) {
            return
        }
        changed()
    }

    fun delete(id: String) {
        FileSystem.SYSTEM.delete(path(id).toPath(), mustExist = false)
        changed()
    }

    /** A new page showing its own copy of the template, or the plain page when the file is gone. */
    fun page(id: String, page: NotebookPage): NotebookPage {
        val copy = documentsPath("media") + "/" + newId() + ".jpg"
        return try {
            FileSystem.SYSTEM.copy(path(id).toPath(), copy.toPath())
            page.withTemplatePicture(InkImage(path = copy, x = 0f, y = 0f, width = 1f, height = 1f))
        } catch (_: okio.IOException) {
            page
        }
    }
}
