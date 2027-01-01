package com.allient.folio

import com.allient.folio.home.LibrarySettings
import com.allient.folio.reader.ReaderAnnotation
import com.allient.folio.reader.ReaderDocument
import com.allient.folio.reader.ReaderJson
import com.squareup.zstd.okio.zstdCompress
import com.squareup.zstd.okio.zstdDecompress
import okio.BufferedSink
import okio.BufferedSource
import okio.FileSystem
import okio.HashingSink
import okio.Path
import okio.Path.Companion.toPath
import okio.SYSTEM
import okio.Sink
import okio.Source
import okio.blackholeSink
import okio.buffer
import okio.openZip
import okio.use

/** What a `.folio` archive held, ready to join the library. Its files are already in the media folder. */
class ImportedArchive(val notebooks: List<Notebook>, val settings: LibrarySettings, val books: List<ImportedBook>)

/** A book of a library backup: its details and marks, never its file. */
data class ImportedBook(val document: ReaderDocument, val annotations: List<ReaderAnnotation>)

/** A notebook, or a whole library, that can't be written or read. The message is for the person. */
class ArchiveException(message: String) : Exception(message)

/**
 * Reads and writes the `.folio` archives Android writes: a ZIP with `manifest.json`, Zstandard JSON and the files it
 * names (see docs/architecture/portable-format.md). Safe to call off the main thread.
 */
class FolioArchives(private val media: String, private val scratch: String) {
    private val files = FileSystem.SYSTEM
    private val limits = BackupLimits()

    /** Writes [note] to a new archive and returns its path. */
    @Throws(Exception::class)
    fun export(note: Notebook): String = writeArchive(note.title) { directory, assets ->
        val manifest = directory / "manifest.json"
        files.write(manifest) { writeUtf8(ArchiveJson.manifest("notebook", nowMillis(), 1, "notebookPath", "notebook.json.zst")) }
        listOf("manifest.json" to manifest, "notebook.json.zst" to writeNotebook(note, directory / "notebook.json.zst", assets))
    }

    /** Writes the whole library to a new archive: every notebook and folder, and each book's details and marks. */
    @Throws(Exception::class)
    fun exportLibrary(notebooks: List<Notebook>, settings: LibrarySettings, books: List<ImportedBook>): String =
        writeArchive("Folio Library Backup") { directory, assets ->
            if (notebooks.size + 2 > BackupSizes.MAX_BACKUP_ENTRIES) throw ArchiveException("The library holds too many notebooks")
            val manifest = directory / "manifest.json"
            files.write(manifest) { writeUtf8(ArchiveJson.manifest("library", nowMillis(), notebooks.size, "libraryPath", "library.json.zst")) }
            val index = notebooks.mapIndexed { number, note ->
                val path = "notebooks/${note.id.replace(Regex("[^A-Za-z0-9._-]"), "_")}/notebook.json.zst"
                Triple(note.id, path, writeNotebook(note, directory / "$number.json.zst", assets))
            }
            // Android refuses a book in a folder the archive doesn't have, and two books with one file.
            val folders = settings.folders.map { it.id }.toSet()
            val shelf = books.groupBy { it.document.contentHash }.values.map { same ->
                val document = same.first().document
                ImportedBook(if (document.folderId in folders) document else document.copy(folderId = null), same.flatMap { it.annotations })
            }
            val library = directory / "library.json.zst"
            files.sink(library).zstdCompress().buffer().use { out ->
                out.writeUtf8(ArchiveJson.libraryHead(settings, index.map { it.first to it.second }).dropLast(1))
                out.writeUtf8(",\"reader\":")
                val marks = shelf.associate { it.document.id to it.annotations }
                ReaderJson.writeLibrary(shelf.map { it.document }, { id, each -> marks[id].orEmpty().forEach(each) }) { _, text -> out.writeUtf8(text) }
                out.writeUtf8("}")
            }
            listOf("manifest.json" to manifest) + index.map { it.second to it.third } + ("library.json.zst" to library)
        }

    /** Zips what [content] wrote, then the files its notebooks named; the result is the only file left behind. */
    private fun writeArchive(title: String, content: (Path, Assets) -> List<Pair<String, Path>>): String {
        val directory = "$scratch/${newId()}".toPath()
        files.createDirectories(directory)
        val assets = Assets()
        val entries = content(directory, assets)
        if (entries.size + assets.files.size > BackupSizes.MAX_BACKUP_ENTRIES) throw ArchiveException("The library holds too many files")
        val name = title.map { if (it.isLetterOrDigit() || it in " -_()") it else '_' }.joinToString("").trim().take(80).ifEmpty { "Notebook" }
        val archive = directory / "$name.folio"
        files.write(archive) { writeStoredZip(entries + assets.files.toList()) }
        entries.forEach { files.delete(it.second) }
        return archive.toString()
    }

    /** The files an archive carries, each once, under the name its JSON uses. */
    private inner class Assets {
        val files = linkedMapOf<String, Path>()
        private val names = mutableMapOf<String, String>()
        fun entry(stored: String): String = names.getOrPut(stored) {
            val system = this@FolioArchives.files
            // Stored paths are absolute, and the app's folder moves between installs.
            val file = stored.toPath().takeIf(system::exists) ?: "$media/${stored.substringAfterLast('/')}".toPath().takeIf(system::exists)
                ?: throw ArchiveException("A picture or file of a notebook is missing")
            "assets/${names.size}_${stored.substringAfterLast('/')}".also { files[it] = file }
        }
    }

    private fun writeNotebook(note: Notebook, to: Path, assets: Assets): Path {
        files.sink(to).zstdCompress().buffer().use { out ->
            NotebookJson.notebook(note.copy(attachments = note.attachments.map { it.copy(path = assets.entry(it.path)) }, coverImage = note.coverImage.ifEmpty { null }?.let(assets::entry).orEmpty()), { out.writeUtf8(it) }) { page ->
                NotebookJson.page(page.copy(
                    images = page.images.map { it.copy(path = assets.entry(it.path), video = if (it.video.isEmpty()) "" else assets.entry(it.video)) },
                    texts = page.texts.map { item -> if (item.fontFiles.isEmpty()) item else item.copy(fontFiles = item.fontFiles.map(assets::entry)) },
                ))
            }
        }
        return to
    }

    /** Reads a notebook or library archive. Everything gets new ids, so it never replaces what is already there. */
    @Throws(Exception::class)
    fun read(path: String): ImportedArchive {
        val directory = "$scratch/${newId()}".toPath()
        val written = mutableListOf<String>()
        try {
            files.createDirectories(directory)
            files.createDirectories(media.toPath())
            val zip = try { files.openZip(path.toPath()) } catch (_: okio.IOException) { throw ArchiveException("This is not a Folio file") }
            val entries = zip.listRecursively("/".toPath()).filter { zip.metadata(it).isRegularFile }
                .associateBy { it.toString().removePrefix("/") }
            if (entries.size > BackupSizes.MAX_BACKUP_ENTRIES) throw ArchiveException("The file holds too many files")
            if (!entries.keys.all(ArchivePaths::isSafe)) throw ArchiveException("The file is damaged")

            var total = 0L
            var allowed = limits.totalBytes
            fun copy(name: String, to: Path, limit: Long): Path {
                val entry = entries[name] ?: throw ArchiveException("The file is damaged: $name is missing")
                val raw: Source = zip.source(entry)
                (if (name.endsWith(".zst")) raw.zstdDecompress() else raw).use { source ->
                    files.sink(to).use { sink ->
                        total += copyBounded(source, sink, minOf(limit, allowed - total)) { throw ArchiveException("The file is too large to import") }
                    }
                }
                return to
            }
            fun text(name: String, limit: Long) = files.read(copy(name, directory / newId(), limit)) { readUtf8() }

            val reader = NotebookJsonReader()
            val manifest = reader.metadata(text("manifest.json", limits.metadataBytes))
            if (manifest.optString("format") !in setOf(ArchiveFormat.ARCHIVE, ArchiveFormat.LEGACY_ARCHIVE) || manifest.optInt("formatVersion") != 1) {
                throw ArchiveException("This Folio file is from a version this app can't read")
            }

            if (manifest.optString("archiveType") == "library") allowed = limits.libraryBytes
            val assets = mutableMapOf<String, String>()
            fun asset(name: String): String = assets.getOrPut(name) {
                if (!name.startsWith("assets/") || name !in entries) throw ArchiveException("The file is damaged: a picture is missing")
                val target = "$media/${newId()}_${name.substringAfterLast('/').takeLast(80)}"
                written.add(target)
                copy(name, target.toPath(), BackupSizes.MAX_ASSET_BYTES)
                target
            }
            fun notebook(name: String): Notebook {
                val json = copy(name, directory / newId(), limits.totalBytes)
                val note = reader.read({ Utf8CharSource(files.source(json).buffer()) }, limits.metadataBytes, limits.pageChars,
                    { throw ArchiveException("The notebook is too large to import") }) { ArchivePaths.visit(it, ::asset) }
                files.delete(json)
                return note.withNewIds()
            }

            val compressed = if ("notebook.json.zst" in entries) "notebook.json.zst" else "notebook.json"
            if (manifest.optString("archiveType") != "library") {
                return ImportedArchive(listOf(notebook(compressed).copy(deletedAt = 0, folderId = null)), LibrarySettings(), emptyList())
            }
            val libraryText = text(if ("library.json.zst" in entries) "library.json.zst" else "library.json", LIBRARY_LIMIT)
            val library = reader.metadata(libraryText)
            val folders = LibrarySettingsJson.read(libraryText).folders
            val folderIds = folders.associate { it.id to newId() }
            val records = library.optArray("notebooks") ?: JArray()
            val notebooks = List(records.length) { index ->
                val note = notebook(records.getObject(index).getString("path"))
                note.copy(folderId = folderIds[note.folderId])
            }
            // Version 1 reader data pointed at files of the phone that wrote it.
            val shelf = library.optObject("reader")?.takeIf { it.optInt("version") == 2 }?.optArray("documents") ?: JArray()
            val books = List(shelf.length) { index ->
                val json = shelf.getObject(index)
                val marks = json.optArray("annotations") ?: JArray()
                val document = ReaderJson.readDocument(json)
                ImportedBook(document.copy(folderId = folderIds[document.folderId]), List(marks.length) { ReaderJson.readAnnotation(marks.getObject(it)) })
            }
            val moved = folders.map { it.copy(id = folderIds.getValue(it.id), parentId = folderIds[it.parentId]) }
            val downloaded = library.optArray("downloadedTemplates")?.let { list -> List(list.length) { list.getString(it) }.toSet() }.orEmpty()
            return ImportedArchive(notebooks, LibrarySettings(folders = moved, downloaded = downloaded), books)
        } catch (error: Exception) {
            written.forEach { files.delete(it.toPath(), mustExist = false) }
            if (error is ArchiveException) throw error
            throw ArchiveException("The file is damaged and was not imported")
        } finally {
            files.deleteRecursively(directory, mustExist = false)
        }
    }

    private fun Notebook.withNewIds(): Notebook {
        val pageIds = pages.map { newId() }
        return copy(
            id = newId(),
            lastViewedPageId = pageIds.getOrNull(pages.indexOfFirst { it.id == lastViewedPageId }),
            pages = pages.mapIndexed { index, page -> page.copy(
                id = pageIds[index],
                strokes = page.strokes.map { it.copy(id = newId()) },
                texts = page.texts.map { it.copy(id = newId()) },
                images = page.images.map { it.copy(id = newId()) },
            ) },
            attachments = attachments.map { it.copy(id = newId()) },
        )
    }

    /** A ZIP whose entries are stored as they are: the JSON is already compressed, and media rarely shrinks. */
    internal fun BufferedSink.writeStoredZip(entries: List<Pair<String, Path>>) {
        class Entry(val name: ByteArray, val crc: Int, val size: Long, val offset: Long)
        var offset = 0L
        val written = entries.map { (name, file) ->
            val crc = crc32(file)
            val size = files.metadata(file).size ?: 0
            val bytes = name.encodeToByteArray()
            writeIntLe(0x04034b50).writeShortLe(20).writeShortLe(UTF8_NAMES).writeShortLe(0).writeIntLe(DOS_DATE)
            writeIntLe(crc).writeIntLe(size.toInt()).writeIntLe(size.toInt()).writeShortLe(bytes.size).writeShortLe(0).write(bytes)
            files.source(file).use { writeAll(it) }
            Entry(bytes, crc, size, offset).also { offset += 30 + bytes.size + size }
        }
        var directorySize = 0L
        written.forEach {
            writeIntLe(0x02014b50).writeShortLe(20).writeShortLe(20).writeShortLe(UTF8_NAMES).writeShortLe(0).writeIntLe(DOS_DATE)
            writeIntLe(it.crc).writeIntLe(it.size.toInt()).writeIntLe(it.size.toInt()).writeShortLe(it.name.size)
            writeShortLe(0).writeShortLe(0).writeShortLe(0).writeShortLe(0).writeIntLe(0).writeIntLe(it.offset.toInt()).write(it.name)
            directorySize += 46 + it.name.size
        }
        if (offset + directorySize > Int.MAX_VALUE) throw ArchiveException("The notebook is too large to export")
        writeIntLe(0x06054b50).writeShortLe(0).writeShortLe(0).writeShortLe(written.size).writeShortLe(written.size)
        writeIntLe(directorySize.toInt()).writeIntLe(offset.toInt()).writeShortLe(0)
    }

    private fun crc32(file: Path): Int {
        var crc = -1
        files.read(file) {
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = read(buffer)
                if (count < 0) break
                for (i in 0 until count) crc = CRC_TABLE[(crc xor buffer[i].toInt()) and 255] xor (crc ushr 8)
            }
        }
        return crc.inv()
    }

    private companion object {
        const val UTF8_NAMES = 0x0800
        /** 1 January 1980, the first date a ZIP can hold: the manifest carries the real one. */
        const val DOS_DATE = 0x00210000
        const val LIBRARY_LIMIT = 256L * 1024 * 1024
        val CRC_TABLE = IntArray(256) { start ->
            var value = start
            repeat(8) { value = if (value and 1 != 0) 0xEDB88320.toInt() xor (value ushr 1) else value ushr 1 }
            value
        }
    }
}

/** UTF-8 text as the characters [NotebookJsonReader] reads. */
private class Utf8CharSource(private val source: BufferedSource) : CharSource {
    private var low: Char? = null

    override fun read(buffer: CharArray, offset: Int, length: Int): Int {
        var count = 0
        while (count < length) {
            val pending = low
            if (pending != null) {
                buffer[offset + count++] = pending
                low = null
            } else if (source.exhausted()) {
                break
            } else {
                val code = source.readUtf8CodePoint()
                if (code < 0x10000) buffer[offset + count++] = code.toChar()
                else {
                    buffer[offset + count++] = (0xD800 + ((code - 0x10000) shr 10)).toChar()
                    low = (0xDC00 + ((code - 0x10000) and 0x3FF)).toChar()
                }
            }
        }
        return if (count == 0 && length > 0) -1 else count
    }

    override fun close() = source.close()
}
