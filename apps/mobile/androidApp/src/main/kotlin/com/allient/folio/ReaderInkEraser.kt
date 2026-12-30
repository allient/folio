package com.allient.folio

import android.graphics.PointF
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.geometry.Offset
import com.allient.folio.reader.ReaderAnnotation
import org.json.JSONArray
import org.json.JSONObject

/**
 * One gesture of the eraser over the ink of a PDF page. Strokes are cut as in a notebook ([InkGeometry]); while they are,
 * a point's time holds its place along the stroke, so what is left takes its page coordinates, pressures and times from the
 * saved stroke itself and nothing is measured twice.
 */
internal class ReaderInkEraser {
    class Cut(val mark: ReaderAnnotation, val whole: InkStroke, var pieces: List<InkStroke>)

    private val sources = HashMap<String, Cut>()
    val cuts = LinkedHashMap<String, Cut>()
    val loop = mutableListOf<Offset>()
    var last: Offset? = null
        private set

    fun clear() { sources.clear(); cuts.clear(); loop.clear(); last = null }

    private fun source(mark: ReaderAnnotation, stroke: () -> InkStroke) = sources.getOrPut(mark.id) {
        val whole = stroke()
        Cut(mark, whole, listOf(whole.copy(points = whole.points.mapIndexed { index, point -> point.copy(elapsedMillis = index * PLACE) })))
    }

    /** The eraser moved to [to] (fractions of [width] and [height], pixels). True when it took something of [mark]. */
    fun sweep(mark: ReaderAnnotation, to: Offset, radius: Float, width: Float, height: Float, wholeStroke: Boolean, stroke: () -> InkStroke): Boolean {
        val cut = source(mark, stroke)
        val left = InkGeometry.erase(cut.pieces, last ?: to, to, radius, width, height, wholeStroke) { true }
        if (left === cut.pieces) return false
        // A lone point is no stroke: the reader keeps ink as lines.
        cut.pieces = if (wholeStroke) emptyList() else left.filter { it.points.size > 1 }
        cuts[mark.id] = cut
        return true
    }
    fun moved(to: Offset) { last = to }

    /** Takes the strokes the loop holds, as the notebook's lasso eraser. */
    fun closeLoop(marks: List<Pair<ReaderAnnotation, InkStroke>>) {
        if (loop.size >= 3) {
            val touched = marks.filter { InkGeometry.intersects(it.second, loop) }
            val held = InkGeometry.lassoed(touched.map { it.second }, loop).mapTo(HashSet()) { it.id }
            for ((mark, stroke) in touched) if (stroke.id in held) cuts[mark.id] = Cut(mark, stroke, emptyList())
        }
        loop.clear()
    }

    companion object {
        private const val PLACE = 1000L

        /** [piece] with the times its points were written at. */
        fun timed(piece: InkStroke, whole: InkStroke): InkStroke = piece.copy(points = piece.points.map { point ->
            val (index, part) = place(point, whole.points.size)
            val a = whole.points[index].elapsedMillis; val b = whole.points[(index + 1).coerceAtMost(whole.points.lastIndex)].elapsedMillis
            point.copy(elapsedMillis = a + ((b - a) * part).toLong())
        })

        private fun place(point: InkPoint, count: Int): Pair<Int, Double> {
            val index = (point.elapsedMillis / PLACE).toInt().coerceIn(0, count - 1)
            return index to (point.elapsedMillis % PLACE) / PLACE.toDouble()
        }

        /** The saved form of [piece]: the anchor of the stroke it was cut from with only its own part of the points. */
        fun anchor(anchor: String, piece: InkStroke): String {
            val json = JSONObject(anchor)
            val points = json.getJSONArray("points"); val pressures = json.optJSONArray("pressures"); val times = json.optJSONArray("times")
            val count = points.length()
            fun between(a: Double, b: Double, part: Double) = if (part == 0.0) a else a + (b - a) * part
            val places = piece.points.map { place(it, count) }
            fun next(index: Int) = (index + 1).coerceAtMost(count - 1)
            json.put("points", JSONArray().apply { for ((index, part) in places) {
                val a = points.getJSONArray(index); val b = points.getJSONArray(next(index))
                put(JSONArray().put(between(a.getDouble(0), b.getDouble(0), part)).put(between(a.getDouble(1), b.getDouble(1), part)))
            } })
            if (pressures != null && pressures.length() == count) json.put("pressures", JSONArray().apply { for ((index, part) in places)
                put(Math.round(between(pressures.optDouble(index, 1.0), pressures.optDouble(next(index), 1.0), part) * 1000) / 1000.0) })
            if (times != null && times.length() == count) json.put("times", JSONArray().apply { for ((index, part) in places)
                put(between(times.optDouble(index, 0.0), times.optDouble(next(index), 0.0), part).toLong()) })
            return json.toString()
        }

        /** The stroke of ink from before the notebook's pens, which is a plain line [width] (a fraction of the page) wide. */
        fun plain(mark: ReaderAnnotation, points: List<PointF>, width: Float, aspect: Float) =
            InkStroke("Fineliner", mark.color, width * ReaderInk.PAGE_WIDTH, points.mapIndexed { index, p -> InkPoint(p.x, ReaderInk.strokeY(p.y, aspect), 1f, index.toLong()) }, id = mark.id)
    }
}

/** Undo and redo of a book's ink: what was written and erased while it is open, newest first. */
internal class ReaderInkHistory {
    class Step(val page: Int, val removed: List<ReaderAnnotation>, val added: List<ReaderAnnotation>)
    private val done = mutableStateListOf<Step>()
    private val undone = mutableStateListOf<Step>()
    val canRedo get() = undone.isNotEmpty()

    fun did(removed: List<ReaderAnnotation>, added: List<ReaderAnnotation>) {
        val page = (removed.firstOrNull() ?: added.firstOrNull() ?: return).page
        done += Step(page, removed, added); undone.clear()
        if (done.size > KEPT) done.removeAt(0)
    }

    /** Whether something can be taken back on [pages] whose ink is [ink]: ink from before the book was opened counts too. */
    fun canUndo(pages: List<Int>, ink: List<ReaderAnnotation>) = ink.any { it.page in pages } || done.any { it.page in pages && it.removed.isNotEmpty() }

    fun undo(pages: List<Int>, ink: List<ReaderAnnotation>): Step? {
        while (true) {
            val at = done.indexOfLast { it.page in pages }
            if (at < 0) break
            val step = done.removeAt(at)
            // Its ink is gone already (deleted in Contents): nothing would change.
            if (step.removed.isEmpty() && step.added.none { added -> ink.any { it.id == added.id } }) continue
            undone += step
            return step
        }
        val last = ink.lastOrNull { it.page in pages } ?: return null
        return Step(last.page, emptyList(), listOf(last)).also { undone += it }
    }

    fun redo(): Step? = undone.removeLastOrNull()?.also { done += it }

    private companion object { const val KEPT = 100 }
}
