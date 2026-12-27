package com.allient.folio.desktop

import com.allient.folio.FolioArchives
import com.allient.folio.InkBlock
import com.allient.folio.Notebook
import com.allient.folio.NotebookPage
import com.allient.folio.home.NoteFolder
import com.allient.folio.home.folderTree
import com.allient.folio.matchesAll
import com.allient.folio.migrateInfiniteCanvas
import java.io.File
import java.nio.file.Files

/** The notes of one opened file or, with [mirrored], of a tablet. Their pictures and fonts are in [directory] until [close]. */
internal class OpenLibrary(val name: String, notebooks: List<Notebook>, val folders: List<NoteFolder>, private val directory: File, val mirrored: Mirrored? = null, before: OpenLibrary? = null) {
    val notebooks = notebooks.filter { it.deletedAt == 0L }.sortedByDescending { it.updatedAt }
    val tree = folders.folderTree()
    val media get() = File(directory, "media")
    private val written = mirrored?.notes.orEmpty().associate { it.outline.note.id to it.outline.handwriting }
    /** What the handwriting of each page of [note] says, by the page's id, where the tablet has read it. */
    fun handwriting(note: Notebook): Map<String, String> = written[note.id].orEmpty()
    /** Whether any handwriting was read: only when the person turned that on, on the tablet. */
    val readsHandwriting = written.values.any { it.isNotEmpty() }

    /** Where the pictures of earlier versions go: apart from [media], which another thread fills. */
    val versionMedia get() = File(directory, "versions")

    private class Words(val note: Notebook, val handwriting: Map<String, String>, val all: List<String>)
    private val searched: Map<String, Words> = this.notebooks.associate { note ->
        note.id to (before?.searched?.get(note.id)?.takeIf { it.note === note && it.handwriting == handwriting(note) } ?: Words(note, handwriting(note), listOf(note.title) + note.tags + note.pages.flatMap { words(note, it) }))
    }

    private fun words(note: Notebook, page: NotebookPage) = page.texts.map { it.text } + page.blocks.filter { it.kind == InkBlock.Sticky }.map { it.text } + page.outline + listOfNotNull(handwriting(note)[page.id])
    /** The pages of [note], from 1, that hold every word of [query] by themselves. */
    fun pagesWith(note: Notebook, query: String): List<Int> = note.pages.indices.filter { matchesAll(query, words(note, note.pages[it])) }.map { it + 1 }

    /** The same library after the tablet sent something. */
    fun updated(now: Mirrored) = OpenLibrary(now.name, now.notes.map { it.notebook }, now.folders, directory, now, this)

    /** Whether [note] holds every word of [query]. */
    fun matches(note: Notebook, query: String) = matchesAll(query, searched.getValue(note.id).all)

    /** [folder] and every folder inside it, as they stand in [tree]. */
    fun subtree(folder: String): List<Pair<NoteFolder, Int>> {
        val at = tree.indexOfFirst { it.first.id == folder }
        return if (at < 0) emptyList() else listOf(tree[at]) + tree.drop(at + 1).takeWhile { it.second > tree[at].second }
    }
    private val held by lazy {
        val own = this.notebooks.groupingBy { it.folderId }.eachCount()
        tree.associate { (folder, _) -> folder.id to subtree(folder.id).sumOf { own[it.first.id] ?: 0 } }
    }
    /** How many notes [folder] holds, with the folders inside it. */
    fun held(folder: String) = held[folder] ?: 0

    fun note(id: String?) = notebooks.firstOrNull { it.id == id }
    fun close() { directory.deleteRecursively() }
}

/**
 * Where opened files are unpacked: a private folder of this run, removed when Folio closes. Only here are notes in the
 * clear on the computer ([KeptLibrary] is encrypted). What a killed run left behind is removed by the next one.
 */
internal class Workspace(parent: File = File(System.getProperty("java.io.tmpdir"))) {
    private val root = parent.let {
        it.listFiles { file -> file.isDirectory && file.name.startsWith(PREFIX) }.orEmpty().forEach { left ->
            val process = left.name.removePrefix(PREFIX).substringBefore('-').toLongOrNull() ?: return@forEach
            // The number of a process that ended can belong to a newer one.
            val running = ProcessHandle.of(process).filter { it.info().startInstant().map { start -> start.toEpochMilli() <= left.lastModified() + 1000 }.orElse(true) }
            if (running.isEmpty) left.deleteRecursively()
        }
        Files.createTempDirectory(it.toPath(), "$PREFIX${ProcessHandle.current().pid()}-").toFile()
    }

    /** Reads a `.folio` or `.knotes` file; the file itself is never changed. Throws when it is damaged or unsafe. */
    fun open(file: File, name: String = file.nameWithoutExtension): OpenLibrary {
        val directory = directory()
        try {
            val media = File(directory, "media")
            val read = FolioArchives(media.path, File(directory, "scratch").path).read(file.path)
            return OpenLibrary(name, read.notebooks.map(::migrateInfiniteCanvas), read.settings.activeFolders, directory)
        } catch (error: Throwable) {
            directory.deleteRecursively()
            throw error
        }
    }

    /** An empty library for what a tablet will send. */
    fun mirror(name: String) = OpenLibrary(name, emptyList(), emptyList(), directory(), Mirrored(name))

    private fun directory() = Files.createTempDirectory(root.toPath(), "library").toFile().also { File(it, "media").mkdirs() }

    /** Opens the copy this computer keeps. */
    fun open(kept: KeptLibrary): OpenLibrary {
        kept.keptNotes()?.let { notes ->
            val empty = mirror("")
            return try { empty.updated(notes.load(empty.media)) } catch (error: Throwable) { empty.close(); throw error }
        }
        val file = File(root, "kept.folio")
        try { val name = kept.restore(file); return open(file, name) } finally { file.delete() }
    }

    /** A place for a file that is being made. */
    fun making(end: String): File = File.createTempFile("making", end, root)

    fun close() { root.deleteRecursively() }

    private companion object { const val PREFIX = "folio-desktop-" }
}
