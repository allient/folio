package com.allient.folio

import com.allient.folio.reader.epubOpfPath
import com.allient.folio.reader.epubPackage
import com.allient.folio.reader.epubTitles
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.SYSTEM
import okio.buffer
import okio.openZip
import okio.use
import platform.Foundation.NSTemporaryDirectory

/** A chapter file unpacked from a book: its path inside the book, on disk, its title and its size in bytes. */
class EpubChapter(val href: String, val file: String, val title: String, val size: Long)

/** An EPUB unpacked into [directory], which is all a web view is allowed to read while showing it. */
class UnpackedEpub(val directory: String, val chapters: List<EpubChapter>)

private const val MAX_ENTRY_BYTES = 32L * 1024 * 1024
private const val MAX_BOOK_BYTES = 512L * 1024 * 1024

/** Unpacks the book at [path]; null when it is not a readable EPUB or is protected by DRM. */
fun unpackEpub(path: String, id: String): UnpackedEpub? = try {
    val system = FileSystem.SYSTEM
    val zip = system.openZip(path.toPath())
    val target = (NSTemporaryDirectory() + "folio-epub/" + id).toPath()
    system.deleteRecursively(target, mustExist = false)
    var total = 0L
    // Zip entry paths are normalised by okio, and one that climbs out of the book is skipped.
    zip.listRecursively("/".toPath()).forEach { entry ->
        val info = zip.metadata(entry)
        val name = entry.toString().removePrefix("/")
        if (!info.isRegularFile || name.split('/').any { it == ".." }) return@forEach
        val size = info.size ?: 0
        total += size
        if (size > MAX_ENTRY_BYTES || total > MAX_BOOK_BYTES) throw okio.IOException("The book is too large")
        val file = target / name
        system.createDirectories(file.parent!!)
        zip.source(entry).use { source -> system.sink(file).buffer().use { it.writeAll(source) } }
    }
    fun read(name: String): String? = (target / name).takeIf { system.exists(it) }?.let { system.read(it) { readUtf8() } }
    val protection = read("META-INF/encryption.xml").orEmpty()
    val opfPath = read("META-INF/container.xml")?.let { epubOpfPath(it) }
    val opf = opfPath?.let { read(it) }
    if (opf == null || protection.contains("html", ignoreCase = true)) null else {
        val book = epubPackage(opfPath, opf)
        val titles = book.contents?.let { contents -> read(contents)?.let { epubTitles(contents, it) } }.orEmpty()
        val chapters = book.chapters.filter { system.exists(target / it) }.mapIndexed { index, href ->
            EpubChapter(href, (target / href).toString(), titles[href] ?: "Section ${index + 1}", system.metadata(target / href).size ?: 0)
        }
        if (chapters.isEmpty()) null else UnpackedEpub(target.toString(), chapters)
    }
} catch (_: okio.IOException) {
    null
}
