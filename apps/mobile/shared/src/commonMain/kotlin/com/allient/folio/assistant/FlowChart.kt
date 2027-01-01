package com.allient.folio.assistant

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.allient.folio.ConnectorStyle
import com.allient.folio.InkStroke
import com.allient.folio.InkText
import com.allient.folio.NotebookPage
import com.allient.folio.PagePaper
import com.allient.folio.ShapeConnections
import com.allient.folio.ShapeKind
import com.allient.folio.ShapeSide
import com.allient.folio.centredShape
import com.allient.folio.wrappedLines

/**
 * A chart the assistant asks for by its boxes and arrows, laid out by Folio: the model never thinks about places, which it is
 * bad at and which would cost it many tokens. What comes out are ordinary shapes, words and connectors, to move and change by hand.
 */
class FlowChart(val boxes: List<Box>, val arrows: List<Arrow>) {
    class Box(val id: String, val text: String, val kind: String = "step")
    class Arrow(val from: String, val to: String, val label: String = "")

    /** Why it cannot be drawn, for the model to put right; null when it can. */
    fun complaint(): String? {
        val ids = boxes.map { it.id }.toSet()
        val wrong = arrows.firstOrNull { it.from !in ids || it.to !in ids || it.from == it.to }
        return when {
            boxes.isEmpty() -> "There are no boxes"
            boxes.size > MOST -> "At most $MOST boxes"
            ids.size != boxes.size -> "Two boxes have the same id"
            boxes.any { it.text.isBlank() } -> "A box has no text"
            wrong != null -> "The arrow ${wrong.from} > ${wrong.to} does not join two boxes"
            rows().any { it.size > ACROSS } -> "Too wide: at most $ACROSS boxes may follow the same box or stand beside each other"
            else -> null
        }
    }

    /** The boxes in rows from top to bottom: each under the last of those that lead to it. An arrow that would close a circle is left out here. */
    internal fun rows(): List<List<Box>> {
        val next = arrows.groupBy({ it.from }, { it.to }); val state = mutableMapOf<String, Int>(); val back = mutableSetOf<Pair<String, String>>()
        fun walk(id: String) {
            state[id] = 1
            next[id].orEmpty().forEach { to -> when (state[to]) { null -> walk(to); 1 -> back += id to to } }
            state[id] = 2
        }
        boxes.forEach { if (it.id !in state) walk(it.id) }
        val row = boxes.associate { it.id to 0 }.toMutableMap()
        repeat(boxes.size) { for (a in arrows) if (a.from to a.to !in back && a.from in row && a.to in row) row[a.to] = maxOf(row.getValue(a.to), row.getValue(a.from) + 1) }
        val rows = boxes.groupBy { row.getValue(it.id) }.toList().sortedBy { it.first }.map { it.second }.toMutableList()
        // Each stands about under what leads to it.
        for (index in 1..rows.lastIndex) {
            val above = rows[index - 1].withIndex().associate { (at, box) -> box.id to (at + .5f) / rows[index - 1].size }
            rows[index] = rows[index].sortedBy { box -> arrows.filter { it.to == box.id }.mapNotNull { above[it.from] }.average().takeIf { !it.isNaN() } ?: .5 }
        }
        return rows
    }

    /**
     * [page] with the chart under [top] (a fraction of its height), or null when it does not fit there. [aspect] is the page's
     * height / width and [widthOf] measures a line of a text as a fraction of the page's width.
     */
    fun on(page: NotebookPage, layer: String, top: Float, aspect: Float, endless: Boolean, like: InkText, widthOf: (String, InkText) -> Float): NotebookPage? {
        val width = 1000f; val height = width * aspect; val rows = rows(); val most = rows.maxOf { it.size }
        val ink = PagePaper.inkOn(page.paperColor, INK)
        val cell = ((1f - EDGE * 2 - GAP * (most - 1)) / most).coerceAtMost(.42f) * width
        for (size in SIZES) {
            val style = like.copy(size = size, alignment = "Center", color = INK, layerId = layer)
            val line = size * LINE / 600f * width
            // A decision's words stand in the middle half of its diamond.
            fun lines(box: Box) = wrappedLines(box.text.trim(), cell / width * (if (box.kind == "decision") .62f else .86f)) { widthOf(it, style) }
            fun tall(box: Box) = lines(box).size * line * (if (box.kind == "decision") 1.9f else 1f) + line * 1.3f
            if (boxes.any { box -> lines(box).any { widthOf(it, style) * width > cell * (if (box.kind == "decision") .8f else .96f) } } && size != SIZES.last()) continue
            val heights = rows.map { row -> row.maxOf(::tall) }
            val gap = (if (arrows.any { it.label.isNotBlank() }) 52f else 40f) * width / 600f
            val total = heights.sum() + gap * (rows.size - 1)
            val first = top * height
            if (!endless && first + total > height * (1f - EDGE / aspect)) continue
            val shapes = mutableMapOf<String, InkStroke>(); val words = mutableListOf<InkText>(); val rowOf = mutableMapOf<String, Int>()
            var y = first
            rows.forEachIndexed { index, row ->
                val across = row.size * cell + (row.size - 1) * GAP * width; var x = (width - across) / 2f
                for (box in row) {
                    val own = tall(box); val place = Rect(Offset(x, y + (heights[index] - own) / 2f), androidx.compose.ui.geometry.Size(cell, own))
                    val (kind, fill) = LOOKS[box.kind] ?: LOOKS.getValue("step")
                    shapes[box.id] = InkStroke("Fineliner", ink, 2.2f, centredShape(kind, place, width, height), layerId = layer, engine = "shape-v1", filled = true, fillColor = fill)
                    words += centred(lines(box), place.center, style, line, width, height, widthOf); rowOf[box.id] = index
                    x += cell + GAP * width
                }
                y += heights[index] + gap
            }
            val labels = mutableListOf<InkText>()
            val base = InkStroke("Fineliner", ink, 2.2f, emptyList(), layerId = layer, engine = "shape-v1")
            val lines = arrows.map { arrow ->
                val from = shapes.getValue(arrow.from); val to = shapes.getValue(arrow.to); val steps = rowOf.getValue(arrow.to) - rowOf.getValue(arrow.from)
                val a = ShapeConnections.box(from, width, height); val b = ShapeConnections.box(to, width, height)
                val covered = steps > 1 && shapes.any { (id, s) -> id != arrow.from && id != arrow.to && ShapeConnections.box(s, width, height).let { it.top > a.bottom && it.bottom < b.top && it.left < a.center.x && it.right > a.center.x } }
                val (out, into) = when {
                    steps == 0 -> if (a.center.x < b.center.x) ShapeSide.Right to ShapeSide.Left else ShapeSide.Left to ShapeSide.Right
                    // Back up, or past a box in the way: around the side.
                    steps < 0 || covered -> if (a.center.x < width / 2 - 1f) ShapeSide.Left to ShapeSide.Left else ShapeSide.Right to ShapeSide.Right
                    else -> ShapeSide.Down to ShapeSide.Up
                }
                val start = ShapeConnections.endAt(from, out, width, height); val end = ShapeConnections.endAt(to, into, width, height)
                val route = ShapeConnections.route(ConnectorStyle(), start, end, width / 600f, emptyList())
                val gaps = if (arrow.label.isBlank()) emptyList() else {
                    val small = style.copy(size = (size - 2f).coerceAtLeast(8f), color = ink); val high = small.size * LINE / 600f * width
                    val said = arrow.label.trim().take(40); val at = ShapeConnections.at(route, ShapeConnections.length(route) / 2f); val wide = widthOf(said, small) * width
                    labels += centred(listOf(said), at, small, high, width, height, widthOf)
                    listOf(Rect(at.x - wide / 2 - 6f, at.y - high / 2, at.x + wide / 2 + 6f, at.y + high / 2))
                }
                ShapeConnections.draw(base.copy(id = com.allient.folio.newId()), ConnectorStyle(), start, end, width, height, endless, gaps)
            }
            return page.copy(strokes = page.strokes + lines + shapes.values, texts = page.texts + words + labels)
        }
        return null
    }

    private fun centred(lines: List<String>, at: Offset, style: InkText, line: Float, width: Float, height: Float, widthOf: (String, InkText) -> Float): InkText {
        val letters = line / LINE
        // A text's place is the foot of its first line; small letters look centred a little above the middle of the line.
        return style.copy(id = com.allient.folio.newId(), text = lines.joinToString("\n"), x = at.x / width, y = (at.y - line * lines.size / 2f + letters * .98f) / height,
            boxWidth = (lines.maxOf { widthOf(it, style) } + .02f).coerceIn(.08f, 1f))
    }

    companion object {
        const val MOST = 24
        const val ACROSS = 4
        val KINDS = listOf("start", "step", "decision", "data", "end")
        private const val EDGE = .06f
        private const val GAP = .05f
        private const val LINE = 1.25f
        private const val INK = 0xFF252525.toInt()
        private val SIZES = listOf(18f, 16f, 14f, 12f, 10f)
        /** The shape of each kind and its pale fill, on which dark words are read on any paper. */
        private val LOOKS = mapOf("start" to (ShapeKind.Capsule to 0xFFD9ECE5.toInt()), "end" to (ShapeKind.Capsule to 0xFFD9ECE5.toInt()), "step" to (ShapeKind.RoundedRectangle to 0xFFFFFFFF.toInt()),
            "decision" to (ShapeKind.Diamond to 0xFFFFF0C2.toInt()), "data" to (ShapeKind.Parallelogram to 0xFFE1EAF7.toInt()))
    }
}
