package com.allient.folio

import com.allient.folio.reader.AnnotationKind
import com.allient.folio.reader.ReaderAnnotation
import com.allient.folio.reader.ReaderDocument
import org.json.JSONArray
import org.json.JSONObject

/**
 * The org.json code for the reader's books and annotations, the backup manifest and the library row that `ReaderJson`
 * and `ArchiveJson` replaced, frozen as the reference for their bytes. Do not change it; `ReaderJsonTest` compares both.
 */
object LegacyReaderJson {
        /** A book as `library.json` stores it, without its annotations: no file paths. */
    fun backupDocument(d: ReaderDocument): JSONObject = writeDocument(d).put("path", "").put("cover", JSONObject().put("path", "")).put("sourceUri", d.sourceUri)
    fun writeDocument(d: ReaderDocument): JSONObject = JSONObject().put("id", d.id).put("title", d.title).put("author", d.author).put("format", d.format)
        .put("path", d.path).put("cover", JSONObject().put("path", d.coverPath)).put("hash", d.contentHash).put("pageCount", d.pageCount).put("locator", d.locator).put("progress", d.progress).put("openedAt", d.openedAt).put("sourceUri",d.sourceUri).put("folderId", d.folderId)
        .put("favorite", d.favorite).put("createdAt", d.createdAt).put("deletedAt", d.deletedAt)
    fun readDocument(j: JSONObject) = ReaderDocument(j.getString("id"), j.getString("title"), j.optString("author"), j.getString("format"), j.optString("path"), j.optJSONObject("cover")?.optString("path").orEmpty(), j.getString("hash"), j.optInt("pageCount"), j.optString("locator"), j.optDouble("progress", 0.0), j.optLong("openedAt"), j.optString("sourceUri"), j.optString("folderId").takeIf { it.isNotBlank() },
        j.optBoolean("favorite", false), j.optLong("createdAt", 0).coerceAtLeast(0), j.optLong("deletedAt", 0).coerceAtLeast(0))
    fun writeAnnotation(a: ReaderAnnotation): JSONObject = JSONObject().put("id", a.id).put("documentId", a.documentId).put("kind", a.kind.name).put("anchor", a.anchor).put("quote", a.quote).put("note", a.note).put("color", a.color).put("createdAt", a.createdAt).put("updatedAt", a.updatedAt)
    fun readAnnotation(j: JSONObject) = ReaderAnnotation(j.getString("id"), j.getString("documentId"), AnnotationKind.valueOf(j.getString("kind")), j.getString("anchor"), j.optString("quote"), j.optString("note"), j.getInt("color"), j.getLong("createdAt"), j.getLong("updatedAt"))

    /** `ReaderSnapshot.writeJson` as it was: one book at a time, then its annotations. */
    fun library(books: List<ReaderDocument>, annotations: (String) -> List<ReaderAnnotation>): String {
        val out = StringBuilder("{\"version\":2,\"documents\":[")
        books.forEachIndexed { index, book ->
            if (index > 0) out.append(',')
            val shell = backupDocument(book).put("annotations", JSONArray()).toString()
            out.append(shell.dropLast(2))
            annotations(book.id).forEachIndexed { n, a -> if (n > 0) out.append(','); out.append(writeAnnotation(a).toString()) }
            out.append("]}")
        }
        return out.append("]}").toString()
    }

    fun folderJson(folder: com.allient.folio.home.NoteFolder): JSONObject = JSONObject(LegacyNotebookJson.folder(folder))

    fun manifest(type: String, notebookCount: Int, createdAt: Long) = JSONObject()
        .put("format", "application/vnd.folio.archive+zip")
        .put("formatVersion", 1)
        .put("archiveType", type)
        .put("createdAt", createdAt)
        .put("compression", "zip+zstd-json")
        .put("notebookSchema", "urn:folio:schema:notebook:2")
        .put("librarySchema", "urn:folio:schema:library:1")
        .put("encrypted", false)
        .put("notebookCount", notebookCount)

    fun libraryManifest(count: Int, createdAt: Long) = manifest("library", count, createdAt).put("libraryPath", "library.json.zst").put("notebookCount", count).toString()
    fun notebookManifest(createdAt: Long) = manifest("notebook", 1, createdAt).put("notebookPath", "notebook.json.zst").toString()

    fun libraryHead(settings: com.allient.folio.home.LibrarySettings, index: List<Pair<String, String>>): String {
        val array = JSONArray()
        index.forEach { (id, path) -> array.put(JSONObject().put("id", id).put("path", path)) }
        return JSONObject()
            .put("schemaVersion", 1)
            .put("folders", JSONArray().apply { settings.folders.forEach { put(folderJson(it)) } })
            .put("downloadedTemplates", JSONArray().apply { settings.downloaded.sorted().forEach(::put) })
            .put("notebooks", array)
            .toString()
    }

    fun signatureHead(settings: com.allient.folio.home.LibrarySettings) =
        JSONObject().put("folders", JSONArray().apply { settings.folders.forEach { put(folderJson(it)) } }).put("downloaded", JSONArray(settings.downloaded.sorted())).toString()

    fun settingsRow(settings: com.allient.folio.home.LibrarySettings) =
        JSONObject().put("folders", JSONArray().apply { settings.folders.forEach { put(folderJson(it)) } }).put("downloads", JSONArray(settings.downloaded.toList())).toString()

    fun readSettingsRow(text: String): com.allient.folio.home.LibrarySettings {
        val json = JSONObject(text)
        val folders = json.optJSONArray("folders") ?: JSONArray()
        val downloads = json.optJSONArray("downloads") ?: JSONArray()
        return com.allient.folio.home.LibrarySettings(
            folders = List(folders.length()) { index -> folders.getJSONObject(index).let {
                com.allient.folio.home.NoteFolder(it.getString("id"), it.getString("name"), it.optString("color", "sage"), it.optString("style", "classic"), it.optLong("deletedAt", 0).coerceAtLeast(0),
                    it.optString("parentId").takeIf { parent -> parent.isNotBlank() })
            } },
            downloaded = List(downloads.length()) { downloads.getString(it) }.toSet(),
        )
    }
}
