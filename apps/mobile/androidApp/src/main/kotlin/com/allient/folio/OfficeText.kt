package com.allient.folio

import android.util.Base64
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * The text the Office renderer lifted off the printed pages (`office-renderer/src/text-blocks.js`): per printed page,
 * blocks positioned as fractions of that page, and the font files they use, written to the cache as they arrive.
 * The owner deletes [faces]' files with [deleteFiles] once they are copied.
 */
internal class OfficeText(val pages: List<List<Block>>, val faces: Map<String, Face>) {
    class Block(
        val text: String, val x: Float, val baseline: Float, val pitch: Float, val size: Float, val align: String,
        val color: Int, val bold: Boolean, val italic: Boolean, val faces: List<String>, val font: String,
    )

    class Face(val id: String, val family: String, val bold: Boolean, val italic: Boolean, val file: File)

    fun deleteFiles() { faces.values.forEach { it.file.delete() } }

    /** Receives the renderer's font files (`FolioOffice.face(id, base64)`) before its result. */
    class Collector(private val directory: File) {
        private val files = java.util.concurrent.ConcurrentHashMap<String, File>()

        fun add(id: String, base64: String) {
            if (files.size >= MAX_FACES || id.length > 64) return
            val bytes = try { Base64.decode(base64, Base64.DEFAULT) } catch (error: IllegalArgumentException) { Log.w(TAG, "Bad font data for $id"); return }
            if (bytes.size > MAX_FACE_BYTES) return
            val file = File(directory, "office-face-${UUID.randomUUID()}.ttf").apply { writeBytes(bytes) }
            files.put(id, file)?.delete()
        }

        /** The text of the renderer's result, or null when it lifted none; files that no block uses are deleted. */
        fun text(result: JSONObject): OfficeText? {
            val pages = result.optJSONArray("textPages") ?: run { discard(); return null }
            val faceInfo = result.optJSONArray("faces")
            val faces = mutableMapOf<String, Face>()
            for (i in 0 until (faceInfo?.length() ?: 0)) {
                val face = faceInfo!!.getJSONObject(i)
                val id = face.optString("id")
                val file = files[id] ?: continue
                faces[id] = Face(id, face.optString("family"), face.optBoolean("bold"), face.optBoolean("italic"), file)
            }
            files.filterKeys { it !in faces }.values.forEach(File::delete)
            val blocks = (0 until pages.length()).map { index ->
                val page = pages.getJSONArray(index)
                (0 until page.length()).mapNotNull { blockIndex -> block(page.getJSONObject(blockIndex), faces.keys) }
            }
            return OfficeText(blocks, faces)
        }

        fun discard() { files.values.forEach(File::delete); files.clear() }

        private fun block(json: JSONObject, known: Set<String>): Block? {
            val text = json.optString("text").takeIf { it.isNotBlank() } ?: return null
            val color = runCatching { android.graphics.Color.parseColor(json.optString("color", "#000000")) }.getOrDefault(android.graphics.Color.BLACK)
            val ids = json.optJSONArray("faces")?.let { array -> (0 until array.length()).map(array::getString) }.orEmpty().filter { it in known }
            return Block(
                text = text, x = json.optDouble("x").toFloat(), baseline = json.optDouble("baseline").toFloat(),
                pitch = json.optDouble("pitch", 0.0).toFloat(), size = json.optDouble("size").toFloat(),
                align = json.optString("align", "Start").takeIf { it in setOf("Start", "Center", "End") } ?: "Start",
                color = color, bold = json.optBoolean("bold"), italic = json.optBoolean("italic"), faces = ids,
                font = json.optString("font", "Sans").takeIf { it in setOf("Sans", "Serif", "Mono") } ?: "Sans",
            ).takeIf { listOf(it.x, it.baseline, it.size, it.pitch).all { value -> value.isFinite() } && it.size > 0f }
        }
    }

    private companion object {
        const val TAG = "OfficeText"
        const val MAX_FACES = 64
        const val MAX_FACE_BYTES = 32 * 1024 * 1024
    }
}
