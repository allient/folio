package com.allient.folio.desktop

import com.allient.folio.BookMarks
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
internal class MirroredNote(val outline: FeedOutline, val pages: Map<String, MirroredPage>, media: File) {
    val notebook: Notebook = migrateInfiniteCanvas(outline.note.copy(coverImage = outline.cover?.let { File(media, it).path }.orEmpty(), pages = outline.pages.map { pages.getValue(it.second).page }.ifEmpty { listOf(NotebookPage()) }))
    val names get() = outline.pages.map { it.second } + pages.values.flatMap { it.files } + listOfNotNull(outline.cover)
}

/** A tablet's notes as this computer has them, and what is marked in its [books], by the name of that content. Replaced as a whole, never changed. */
internal class Mirrored(val name: String, val head: FeedHead? = null, val notes: List<MirroredNote> = emptyList(), books: Map<String, BookMarks> = emptyMap()) {
    /** In the tablet's order; one that is still on its way is left out. Null when the tablet does not tell about books. */
    val books: List<BookMarks>? = head?.books?.mapNotNull { books[it.second] }
    val folders: List<NoteFolder> get() = head?.folders.orEmpty()
}

/** How a note was before it changed. [outline] is the name of its outline and [names] are its pages, pictures and fonts, kept like those of now. */
internal class KeptVersion(val note: String, val at: Long, val edited: Long, val title: String, val pages: Int, val outline: String, val names: List<String>) {
    fun line() = json("note" to note, "at" to at, "edited" to edited, "title" to title, "pages" to pages, "outline" to outline, "names" to jsonList(names)).toString()
    companion object {
        fun of(line: String) = readJson(line).run { KeptVersion(getString("note"), optLong("at"), optLong("edited"), getString("title"), getInt("pages"), getString("outline"), getArray("names").let { all -> List(all.length) { all.getString(it) } }) }
    }
}

/**
 * The notes of a tablet, encrypted, one file for each page and picture, so that a change rewrites only what changed. An index
 * says which of them make up the library. New files are written first, then the index is replaced at once, then what it does
 * not name is deleted: stopped at any point, the library of the old or of the new index is whole.
 */
internal class KeptNotes(private val directory: File, private val key: ByteArray) {
    private val index = File(directory, INDEX)
    private val history = File(directory, VERSIONS)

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

    /** Earlier versions of the notes, the oldest first. A damaged list is an empty one. */
    fun versions(): List<KeptVersion> = if (!history.exists()) emptyList() else runCatching {
        ByteArrayOutputStream().also { EncryptedFile.read(history, key, it) }.toString(Charsets.UTF_8).lines().filter { it.isNotEmpty() }.map(KeptVersion::of)
    }.getOrDefault(emptyList())

    /** The note as it was in [version], with its pictures and fonts in [media], or null when it is not here any more. */
    fun read(version: KeptVersion, media: File): MirroredNote? = try {
        media.mkdirs()
        read(FeedOutline(page(version.outline)!!.decodeToString()), media)
    } catch (_: Exception) { null }

    /** Those of [versions], the oldest first, that stay beside a library that needs the files [current]: at most [MAX_VERSIONS] in [MAX_VERSION_BYTES] of their own. */
    private fun within(versions: List<KeptVersion>, current: Set<String>): List<KeptVersion> {
        val counted = hashSetOf<String>(); var bytes = 0L
        return versions.takeLast(MAX_VERSIONS).asReversed().takeWhile { version ->
            (version.names + version.outline).forEach { if (counted.add(it)) file(it).let { file -> if (file.name !in current) bytes += file.length() } }
            bytes <= MAX_VERSION_BYTES
        }.asReversed()
    }

    /**
     * Makes [library], whose pages and files were all put here, the one that is kept. [also] stays too, for notes on their way,
     * and as many of [versions] as there is room for, which are returned.
     */
    fun save(library: Mirrored, also: Collection<String> = emptyList(), versions: List<KeptVersion> = emptyList()): List<KeptVersion> {
        directory.mkdirs()
        val lines = listOf(library.name, library.head!!.text) + library.notes.map { it.outline.text }
        EncryptedFile.write(index, key, lines.joinToString("\n").byteInputStream())
        val names = library.notes.flatMapTo(also.toHashSet()) { it.names }
        library.head.books?.mapTo(names) { it.second }
        val used = names.mapTo(hashSetOf(INDEX)) { file(it).name }
        val stay = within(versions, used)
        // Before anything is deleted, so that the list never names what is gone.
        if (stay.isEmpty()) history.delete() else {
            val text = stay.joinToString("\n") { it.line() }
            if (text != written) { EncryptedFile.write(history, key, text.byteInputStream()); written = text }
            used += VERSIONS
            stay.flatMapTo(hashSetOf()) { it.names + it.outline }.mapTo(used) { file(it).name }
        }
        directory.listFiles()?.forEach { if (it.name !in used) it.delete() }
        return stay
    }
    /** The list of versions as it was written last. */
    private var written = ""

    private fun read(outline: FeedOutline, name: String, media: File): MirroredPage {
        val files = hashSetOf<String>()
        val page = outline.page(page(name) ?: throw IOException("A page is missing"), media.path) { files += it }
        // A missing one is asked for when the tablet is there again.
        files.forEach { restore(it, media) }
        return MirroredPage(page, files)
    }
    private fun restore(name: String, media: File) { if (!File(media, name).exists()) restoreFile(name, File(media, name)) }
    private fun read(outline: FeedOutline, media: File): MirroredNote {
        outline.cover?.let { restore(it, media) }
        return MirroredNote(outline, outline.pages.associate { (_, name) -> name to read(outline, name, media) }, media)
    }

    /** Reads the library, with its pictures and fonts in [media]. Throws when a piece is missing or damaged. */
    fun load(media: File): Mirrored {
        val lines = ByteArrayOutputStream().also { EncryptedFile.read(index, key, it) }.toString(Charsets.UTF_8).split('\n')
        val notes = lines.drop(2).map { line ->
            read(FeedOutline(line), media)
        }
        val head = FeedHead(lines[1])
        return Mirrored(lines[0], head, notes, head.books.orEmpty().mapNotNull { (_, name) -> book(name)?.let { name to it } }.toMap())
    }

    /** What is marked in a book; without it the library is whole, and the tablet sends it again. */
    fun book(name: String): BookMarks? = page(name)?.let { runCatching { BookMarks(it.decodeToString()) }.getOrNull() }

    companion object {
        private const val INDEX = "index"
        private const val VERSIONS = "versions"
        const val MAX_VERSIONS = 500
        const val MAX_VERSION_BYTES = 200L * 1024 * 1024
        fun complete(directory: File) = File(directory, INDEX).exists()
        fun age(directory: File) = File(directory, INDEX).lastModified()
    }
}
