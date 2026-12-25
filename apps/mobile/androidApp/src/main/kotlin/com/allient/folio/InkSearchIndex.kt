package com.allient.folio

import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject

private val NOT_WRITING = setOf("Highlighter", "Marker", "Spray", "Paint brush", "Chalk")

/** The ink of a page that can be read as writing: not shapes, fills, highlighting or painting. */
internal fun writingStrokes(page: NotebookPage): List<InkStroke> = page.strokes.filter {
    it.points.isNotEmpty() && !it.filled && it.engine != "shape-v1" && it.engine != "fill-cut-v1" && it.brush !in NOT_WRITING
}

/**
 * What the handwriting on each page says, so the library can search it. It is a cache: one file per notebook in
 * [directory], outside the database and backups, rebuilt from the ink whenever it is missing.
 */
internal class InkSearchIndex(private val directory: File) {
    /**
     * Reads the pages that changed since last time with [read] and reports what each notebook says ([onText], notebook id
     * to the text of each page id), first what is already known. A page that cannot be read is tried again next time ([onFailure]).
     */
    suspend fun update(
        notebooks: List<Notebook>,
        language: String,
        read: suspend (List<InkStroke>) -> String,
        onFailure: (Throwable) -> Unit = {},
        onText: suspend (Map<String, Map<String, String>>) -> Unit,
    ) = withContext(Dispatchers.Default) {
        directory.mkdirs()
        val ids = notebooks.mapTo(HashSet()) { it.id }
        // A notebook deleted for good takes its text with it.
        val keys = ids.mapTo(HashSet(), ::fileKey)
        directory.listFiles()?.forEach { if (it.name.removeSuffix(".json") !in keys) it.delete() }
        val known = notebooks.associate { it.id to load(it.id) }
        val texts = known.mapValues { (_, pages) -> texts(pages) }.toMutableMap()
        onText(texts.toMap())
        for (note in notebooks) {
            ensureActive()
            val before = known.getValue(note.id)
            val pages = LinkedHashMap<String, Pair<String, String>>()
            var changed = false
            var finished = false
            try {
                for (page in note.pages) {
                    ensureActive()
                    val strokes = writingStrokes(page)
                    if (strokes.isEmpty()) continue
                    val signature = signature(strokes, language)
                    val cached = before[page.id]
                    if (cached?.first == signature) { pages[page.id] = cached; continue }
                    try {
                        pages[page.id] = signature to read(strokes).replace('\n', ' ')
                        changed = true
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        onFailure(error)
                        // The old reading stays findable until the page can be read again.
                        if (cached != null) pages[page.id] = cached
                    }
                }
                finished = true
            } finally {
                // Leaving the library midway keeps what was read.
                if (!finished && changed) save(note.id, before + pages)
            }
            if (changed || pages.size != before.size) {
                save(note.id, pages)
                texts[note.id] = texts(pages)
                onText(texts.toMap())
            }
        }
    }

    fun clear() { directory.deleteRecursively() }

    private fun signature(strokes: List<InkStroke>, language: String): String {
        var hash = 1
        // Ids alone would miss ink changed in place (pixel erasing, moving): its size and ends count too.
        for (stroke in strokes) {
            hash = 31 * hash + stroke.id.hashCode()
            hash = 31 * hash + stroke.points.size
            stroke.points.firstOrNull()?.let { hash = 31 * hash + it.x.hashCode(); hash = 31 * hash + it.y.hashCode() }
            stroke.points.lastOrNull()?.let { hash = 31 * hash + it.x.hashCode(); hash = 31 * hash + it.y.hashCode() }
        }
        return "$language:${strokes.size}:$hash"
    }

    private fun texts(pages: Map<String, Pair<String, String>>) = pages.mapValues { it.value.second }

    /** A notebook id as a file name: whatever it holds, it stays inside [directory]. */
    private fun fileKey(id: String) = id.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.ifEmpty { "notebook" }

    private fun load(id: String): Map<String, Pair<String, String>> = runCatching {
        val json = JSONObject(File(directory, "${fileKey(id)}.json").readText())
        json.keys().asSequence().associateWith { page -> json.getJSONObject(page).let { it.getString("signature") to it.getString("text") } }
    }.getOrDefault(emptyMap())

    private fun save(id: String, pages: Map<String, Pair<String, String>>) {
        val json = JSONObject()
        pages.forEach { (page, value) -> json.put(page, JSONObject().put("signature", value.first).put("text", value.second)) }
        val temporary = File(directory, "${fileKey(id)}.tmp")
        temporary.writeText(json.toString())
        temporary.renameTo(File(directory, "${fileKey(id)}.json"))
    }
}
