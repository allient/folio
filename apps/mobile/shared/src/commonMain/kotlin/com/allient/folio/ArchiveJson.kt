package com.allient.folio

import com.allient.folio.home.LibrarySettings
import com.allient.folio.home.NoteFolder

/** What a `.folio` archive's manifest says about its format. Legacy `.knotes` archives carry the old id. */
object ArchiveFormat {
    const val ARCHIVE = "application/vnd.folio.archive+zip"
    const val LEGACY_ARCHIVE = "application/vnd.knotes.archive+zip"
    const val NOTEBOOK_SCHEMA = "urn:folio:schema:notebook:2"
    const val LIBRARY_SCHEMA = "urn:folio:schema:library:1"
}

/**
 * The small JSON documents around a backup: the manifest, the head of `library.json`, the library part of the backup
 * signature and the library row of the database. Same bytes on every platform; `ArchiveJsonTest` compares them with the
 * `org.json` code they replaced.
 */
object ArchiveJson {
    /** `manifest.json`; [pathKey] is "notebookPath" or "libraryPath". [sync] is the JSON object a synced copy says about its version. */
    fun manifest(archiveType: String, createdAt: Long, notebookCount: Int, pathKey: String, path: String, sync: String? = null): String =
        JsonWriter(StringBuilder()).beginObject()
            .field("format", ArchiveFormat.ARCHIVE).field("formatVersion", 1).field("archiveType", archiveType)
            .field("createdAt", createdAt).field("compression", "zip+zstd-json")
            .field("notebookSchema", ArchiveFormat.NOTEBOOK_SCHEMA).field("librarySchema", ArchiveFormat.LIBRARY_SCHEMA)
            .field("encrypted", false).field("notebookCount", notebookCount).field(pathKey, path)
            .apply { sync?.let { name("sync").raw(it) } }
            .endObject().out.toString()

    /** `library.json` without its reader data, closed by `}`: the writer drops that brace and carries on with `,"reader":`. */
    fun libraryHead(settings: LibrarySettings, notebooks: List<Pair<String, String>>): String {
        val json = JsonWriter(StringBuilder()).beginObject().field("schemaVersion", 1)
        json.name("folders").beginArray()
        settings.folders.forEach { json.raw(NotebookJson.folder(it)) }
        json.endArray().name("downloadedTemplates").beginArray()
        settings.downloaded.sorted().forEach { json.string(it) }
        json.endArray().name("notebooks").beginArray()
        notebooks.forEach { (id, path) -> json.beginObject().field("id", id).field("path", path).endObject() }
        return json.endArray().endObject().out.toString()
    }

    /** The library part of the backup signature. */
    fun signatureHead(settings: LibrarySettings): String {
        val json = JsonWriter(StringBuilder()).beginObject().name("folders").beginArray()
        settings.folders.forEach { json.raw(NotebookJson.folder(it)) }
        json.endArray().name("downloaded").beginArray()
        settings.downloaded.sorted().forEach { json.string(it) }
        return json.endArray().endObject().out.toString()
    }
}

/** The library row of the database (folders and downloaded templates). */
object LibrarySettingsJson {
    fun write(settings: LibrarySettings): String {
        val json = JsonWriter(StringBuilder()).beginObject().name("folders").beginArray()
        settings.folders.forEach { json.raw(NotebookJson.folder(it)) }
        json.endArray().name("downloads").beginArray()
        settings.downloaded.forEach { json.string(it) }
        return json.endArray().endObject().out.toString()
    }

    fun read(text: String): LibrarySettings {
        val json = NotebookJsonReader().metadata(text)
        val folders = json.optArray("folders") ?: JArray()
        val downloads = json.optArray("downloads") ?: JArray()
        return LibrarySettings(
            folders = List(folders.length) { index ->
                folders.getObject(index).let {
                    NoteFolder(it.getString("id"), it.getString("name"), it.optString("color", "sage"), it.optString("style", "classic"), it.optLong("deletedAt", 0).coerceAtLeast(0),
                        it.optString("parentId").takeIf { parent -> parent.isNotBlank() }, it.optInt("exam", 0).coerceAtLeast(0))
                }
            },
            downloaded = List(downloads.length) { downloads.getString(it) }.toSet(),
        )
    }
}
