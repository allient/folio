package com.allient.folio.desktop

import com.allient.folio.FeedHead
import com.allient.folio.FeedOutline
import com.allient.folio.LibraryFeed
import com.allient.folio.Notebook
import com.allient.folio.NotebookPage
import com.allient.folio.home.NoteFolder
import com.allient.folio.migrateInfiniteCanvas
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** A page and the names of the pictures and fonts it shows, also of those that could not be had. */
internal class MirroredPage(val page: NotebookPage, val files: Set<String>)

/** A whole note of a tablet: [pages] has the content behind each name in the [outline]. */
internal class MirroredNote(val outline: FeedOutline, val pages: Map<String, MirroredPage>) {
    val notebook: Notebook = migrateInfiniteCanvas(outline.note.copy(pages = outline.pages.map { pages.getValue(it.second).page }.ifEmpty { listOf(NotebookPage()) }))
    val names get() = outline.pages.map { it.second } + pages.values.flatMap { it.files }
}

/** A tablet's notes as this computer has them. Replaced as a whole, never changed. */
internal class Mirrored(val name: String, val head: FeedHead? = null, val notes: List<MirroredNote> = emptyList()) {
    val folders: List<NoteFolder> get() = head?.folders.orEmpty()
}

/**
 * The notes of a tablet, encrypted, one file for each page and picture, so that a change rewrites only what changed. An index
 * says which of them make up the library. New files are written first, then the index is replaced at once, then what it does
 * not name is deleted: stopped at any point, the library of the old or of the new index is whole.
 */
internal class KeptNotes(private val directory: File, private val key: ByteArray) {
    private val index = File(directory, INDEX)

    /** Named after the key too: the name of a page says nothing about the page to somebody who only has the disk. */
    private fun file(name: String) = File(directory, Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, algorithm)); doFinal(name.toByteArray()) }.copyOf(16).joinToString("") { "%02x".format(it) })

    fun has(name: String) = file(name).exists()

    fun putPage(name: String, bytes: ByteArray) {
        directory.mkdirs()
        val packed = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(bytes) } }.toByteArray()
        EncryptedFile.write(file(name), key, packed.inputStream())
    }
    /** A page, or null when it is not here or damaged; then the tablet sends it again. */
    fun page(name: String): ByteArray? = if (!has(name)) null else runCatching {
        val packed = ByteArrayOutputStream().also { EncryptedFile.read(file(name), key, it) }.toByteArray()
        GZIPInputStream(ByteArrayInputStream(packed)).readBytes().takeIf { LibraryFeed.pageName(it) == name }
    }.getOrNull()

    fun putFile(name: String, from: File) { directory.mkdirs(); from.inputStream().use { EncryptedFile.write(file(name), key, it) } }
    /** Puts a picture or font in [to]; false when it is not here or damaged. */
    fun restoreFile(name: String, to: File): Boolean {
        if (!has(name)) return false
        val part = File(to.path + ".part")
        return try { part.outputStream().buffered().use { EncryptedFile.read(file(name), key, it) }; part.renameTo(to) } catch (_: IOException) { false } finally { part.delete() }
    }

    /** Makes [library], whose pages and files were all put here, the one that is kept. [also] stays too, for notes on their way. */
    fun save(library: Mirrored, also: Collection<String> = emptyList()) {
        directory.mkdirs()
        val lines = listOf(library.name, library.head!!.text) + library.notes.map { it.outline.text }
        EncryptedFile.write(index, key, lines.joinToString("\n").byteInputStream())
        val used = library.notes.flatMapTo(also.toHashSet()) { it.names }.mapTo(hashSetOf(INDEX)) { file(it).name }
        directory.listFiles()?.forEach { if (it.name !in used) it.delete() }
    }

    /** Reads the library, with its pictures and fonts in [media]. Throws when a piece is missing or damaged. */
    fun load(media: File): Mirrored {
        val lines = ByteArrayOutputStream().also { EncryptedFile.read(index, key, it) }.toString(Charsets.UTF_8).split('\n')
        val notes = lines.drop(2).map { line ->
            val outline = FeedOutline(line)
            MirroredNote(outline, outline.pages.associate { (_, name) ->
                val files = hashSetOf<String>()
                val page = outline.page(page(name) ?: throw IOException("A page is missing"), media.path) { files += it }
                // A missing one is asked for when the tablet is there again.
                files.forEach { if (!File(media, it).exists()) restoreFile(it, File(media, it)) }
                name to MirroredPage(page, files)
            })
        }
        return Mirrored(lines[0], FeedHead(lines[1]), notes)
    }

    companion object {
        private const val INDEX = "index"
        fun complete(directory: File) = File(directory, INDEX).exists()
        fun age(directory: File) = File(directory, INDEX).lastModified()
    }
}
