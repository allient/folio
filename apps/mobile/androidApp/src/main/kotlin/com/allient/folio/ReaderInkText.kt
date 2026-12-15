package com.allient.folio

import android.content.Context
import com.allient.folio.reader.AnnotationKind
import com.allient.folio.reader.ReaderAnnotation
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * What the handwriting of a PDF says, page by page, so the Contents panel can search it by words. A cache of the
 * recognizer's output (ML Kit Digital Ink, the model Convert to text uses): one file per book in `noBackupFilesDir`,
 * outside the database and backups, rebuilt from the ink when missing. A page is read again only when its ink or the
 * language changed.
 */
internal class ReaderInkText(context: Context, documentId: String) {
    private val file = File(File(context.noBackupFilesDir, "reader-ink-text"), documentId.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.ifEmpty { "book" } + ".json")

    /**
     * Reports the known text of each page ([onText], page to text) at once, then reads the pages that changed one at a
     * time and reports again after each. A page that cannot be read is skipped and tried next time.
     */
    suspend fun update(
        session: PdfReaderSession, annotations: List<ReaderAnnotation>, language: String,
        read: suspend (List<InkStroke>) -> String, onText: suspend (Map<Int, String>) -> Unit,
    ) = withContext(Dispatchers.Default) {
        val pages = annotations.filter { it.kind == AnnotationKind.INK && it.page >= 0 }.groupBy { it.page }.toSortedMap()
        val known = load()
        val kept = LinkedHashMap<Int, Pair<String, String>>()
        val texts = HashMap<Int, String>()
        pages.forEach { (page, marks) ->
            val signature = signature(marks, language)
            known[page]?.takeIf { it.first == signature }?.let { kept[page] = it; texts[page] = it.second }
        }
        onText(texts.toMap())
        var unsaved = 0
        for ((page, marks) in pages) {
            ensureActive()
            if (page in kept) continue
            try {
                val strokes = writing(session, page, marks)
                val text = if (strokes.isEmpty()) "" else read(strokes).replace('\n', ' ')
                kept[page] = signature(marks, language) to text
                texts[page] = text
                unsaved++
                onText(texts.toMap())
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                // Out of memory, a model that could not be downloaded, a page Pdfium refused: leave it for next time.
            }
            if (unsaved >= 10) { save(kept); unsaved = 0 }
        }
        if (unsaved > 0 || kept.size != known.size) save(kept)
    }

    /** The marks of a page as strokes in page fractions, leaving out highlighting and painting that is not writing. */
    private fun writing(session: PdfReaderSession, page: Int, marks: List<ReaderAnnotation>): List<InkStroke> {
        val usable = marks.filter { runCatching { JSONObject(it.anchor).optString("brush") }.getOrDefault("") !in NOT_WRITING_BRUSHES }
        val projected = session.projectAll(page, usable.map { it.anchor })
        return usable.indices.flatMap { index ->
            projected[index].filter { it.size >= 2 }.map { points ->
                InkStroke("Pen", usable[index].color, 2f, points.mapIndexed { i, p -> InkPoint(p.x, p.y, 1f, i * 8L) })
            }
        }
    }

    private fun signature(marks: List<ReaderAnnotation>, language: String): String =
        "$language:${marks.size}:${marks.sumOf { it.id.hashCode().toLong() * 31 + it.updatedAt }}"

    private fun load(): Map<Int, Pair<String, String>> = runCatching {
        val json = JSONObject(file.readText())
        json.keys().asSequence().associate { key -> key.toInt() to json.getJSONObject(key).let { it.getString("s") to it.getString("t") } }
    }.getOrDefault(emptyMap())

    private fun save(pages: Map<Int, Pair<String, String>>) {
        runCatching {
            file.parentFile?.mkdirs()
            val json = JSONObject()
            pages.forEach { (page, value) -> json.put(page.toString(), JSONObject().put("s", value.first).put("t", value.second)) }
            val temp = File(file.parentFile, file.name + ".tmp")
            temp.writeText(json.toString())
            if (!temp.renameTo(file)) { file.delete(); temp.renameTo(file) }
        }
    }

    private companion object {
        val NOT_WRITING_BRUSHES = setOf("Highlighter", "Marker", "Spray", "Paint brush", "Chalk")
    }
}
