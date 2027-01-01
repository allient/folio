package com.allient.folio

import android.graphics.Canvas
import java.io.File

/**
 * What a drag changes (the selected strokes, the arrows that follow them and their words), taken off the page while the
 * drag lasts and drawn over it. The page is then recorded and flattened once, when the drag starts, and not on every
 * move: what a move costs no longer depends on how much ink the page holds. It goes back to its place when the drag ends.
 */
internal class DragLift {
    private val strokes = HashSet<String>()
    private val texts = HashSet<String>()
    /** Too much is moving to be drawn one by one: the page is recorded on every move, as without a lift. */
    private var off = false
    val active get() = strokes.isNotEmpty() || texts.isNotEmpty()

    fun clear() { strokes.clear(); texts.clear(); off = false }

    /** Notes a change of the page's strokes; true when the page without the lifted ones is still the same. */
    fun strokesChanged(before: List<InkStroke>, after: List<InkStroke>) = changed(before, after, strokes) { it.id }
    fun textsChanged(before: List<InkText>, after: List<InkText>) = changed(before, after, texts) { it.id }

    private fun <T> changed(before: List<T>, after: List<T>, lifted: HashSet<String>, id: (T) -> String): Boolean {
        if (off) return false
        // Not the move of a drag: something was added or taken away.
        if (before.size != after.size) { strokes.clear(); texts.clear(); off = true; return false }
        var same = true
        for (i in before.indices) if (before[i] !== after[i]) {
            if (id(before[i]) != id(after[i])) { strokes.clear(); texts.clear(); off = true; return false }
            if (lifted.add(id(after[i]))) same = false
        }
        if (lifted.size > MOST) { strokes.clear(); texts.clear(); off = true; return false }
        return same
    }

    fun <T> without(all: List<T>, texts: Boolean, id: (T) -> String): List<T> =
        (if (texts) this.texts else strokes).let { lifted -> if (lifted.isEmpty()) all else all.filterNot { id(it) in lifted } }

    /** Draws the lifted strokes and words as they are now, in the order they have on the page. */
    fun draw(canvas: Canvas, allStrokes: List<InkStroke>, allTexts: List<InkText>, layers: List<InkLayer>, width: Int, height: Int, filesDir: File, ink: JetpackInkEngine, zoom: Float, ground: HighlightGround) {
        if (!active) return
        for (layer in layers) {
            if (!layer.visible) continue
            if (strokes.isNotEmpty()) for (s in allStrokes) if (s.layerId == layer.id && s.id in strokes) NotebookRenderer.drawStroke(canvas, s, width.toFloat(), height.toFloat(), ink, zoom, ground.multiplies(s))
            if (texts.isEmpty()) continue
            val words = allTexts.filter { it.layerId == layer.id && it.id in texts }
            if (words.isNotEmpty()) NotebookRenderer.drawPage(canvas, NotebookPage(id = "lifted", layers = listOf(layer), texts = words), width, height, filesDir,
                allowImageDecode = false, drawBackground = false, covers = false)
        }
    }

    private companion object { const val MOST = 64 }
}
