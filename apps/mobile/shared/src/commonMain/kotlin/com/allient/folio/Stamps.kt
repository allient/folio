package com.allient.folio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Ready-made line drawings ("stamps") for fast notes, original to Folio and grouped by field. Each is drawn in a 100 x 100
 * box (y down) from [Path]s. [outline] turns one into a single polyline whose points carry pen codes: [LIFT] starts a new
 * line, [EDGE] draws a solid segment to the point and [HIDDEN] a dashed one. These are the codes a 3D solid from the Shapes
 * tool uses, so the host inserts a stamp as one editable shape stroke that moves, resizes, turns, recolours, erases and
 * lassoes like any other ink, and nothing in the notebook format changes.
 */
object Stamps {
    const val LIFT = 0f
    const val EDGE = 1f
    const val HIDDEN = .5f

    /** One line: points as x, y pairs; [closed] joins the end to the start, [dashed] draws hidden lines, [smooth] curves through the points. */
    class Path(val points: FloatArray, val closed: Boolean = false, val dashed: Boolean = false, val smooth: Boolean = false)

    /** A stamp: its English id (kept in the recent list, never in notes), its group and its lines. */
    class Stamp(val id: String, val group: String, val paths: List<Path>)

    const val MEDICAL = "medical"
    const val SCIENCE = "science"
    const val TEACHING = "teaching"
    const val MUSIC = "music"
    const val FLOWCHART = "flowchart"
    const val SOFTWARE = "software"
    const val INTERFACE = "interface"
    const val ARCHITECTURE = "architecture"
    const val CIRCUITS = "circuits"

    /** The groups in the order the picker shows them. */
    val groups: List<String> = listOf(MEDICAL, FLOWCHART, SOFTWARE, INTERFACE, ARCHITECTURE, CIRCUITS, SCIENCE, TEACHING, MUSIC)

    /** The sticker diagrams as stamps, so they can also be placed as editable ink. */
    private val anatomy: List<Stamp> by lazy {
        AnatomyDiagrams.all.map { diagram ->
            val paths = diagram.strokes.map { Path(it.points, it.closed, it.dashed, smooth = true) } +
                diagram.dots.map { (x, y, r) -> StampBuilder().apply { circle(x, y, r) }.paths.single() }
            Stamp(diagram.id, MEDICAL, paths)
        }
    }

    val all: List<Stamp> by lazy { (anatomy + StudyStamps.all + WorkStamps.all).distinctBy { it.id } }

    fun inGroup(group: String): List<Stamp> = all.filter { it.group == group }

    fun byId(id: String): Stamp? = all.firstOrNull { it.id == id }

    /** [stamp] as x, y, code triples in its 100 x 100 box; the first point of every line is a [LIFT]. */
    fun outline(stamp: Stamp, steps: Int = 8): FloatArray {
        val out = ArrayList<Float>()
        for (path in stamp.paths) {
            val line = if (path.smooth) curve(path, steps) else corners(path)
            if (line.size < 4) continue
            val code = if (path.dashed) HIDDEN else EDGE
            for (i in 0 until line.size / 2) { out += line[i * 2]; out += line[i * 2 + 1]; out += if (i == 0) LIFT else code }
        }
        return out.toFloatArray()
    }

    /** Left, top, right and bottom of an [outline]. */
    fun bounds(outline: FloatArray): FloatArray {
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        for (i in 0 until outline.size / 3) {
            val x = outline[i * 3]; val y = outline[i * 3 + 1]
            if (x < l) l = x; if (x > r) r = x; if (y < t) t = y; if (y > b) b = y
        }
        return floatArrayOf(l, t, r, b)
    }

    /**
     * [stamp] placed on a page as fractions of its width and height (x, y, code triples): its drawn part centred on
     * [centerX], [centerY] with its longer side [size] pixels, keeping its shape on a page drawn [pageWidth] x [pageHeight].
     */
    fun placed(stamp: Stamp, centerX: Float, centerY: Float, size: Float, pageWidth: Float, pageHeight: Float): FloatArray {
        val line = outline(stamp)
        if (line.isEmpty() || pageWidth <= 0f || pageHeight <= 0f) return line
        val (l, t, r, b) = bounds(line).let { listOf(it[0], it[1], it[2], it[3]) }
        val scale = size / max(max(r - l, b - t), 1e-3f)
        val midX = (l + r) / 2f; val midY = (t + b) / 2f
        for (i in 0 until line.size / 3) {
            line[i * 3] = centerX + (line[i * 3] - midX) * scale / pageWidth
            line[i * 3 + 1] = centerY + (line[i * 3 + 1] - midY) * scale / pageHeight
        }
        return line
    }

    /** [recent] with [id] moved to the front, at most [limit] long. */
    fun withRecent(recent: List<String>, id: String, limit: Int = 8): List<String> = (listOf(id) + recent.filter { it != id }).take(limit)

    private fun corners(path: Path): FloatArray =
        if (path.closed && path.points.size >= 6) path.points + floatArrayOf(path.points[0], path.points[1]) else path.points

    /** A smooth line through the points: quadratic pieces from midpoint to midpoint, bending at each point, sampled [steps] times. */
    private fun curve(path: Path, steps: Int): FloatArray {
        val p = path.points; val n = p.size / 2
        if (n < 3) return corners(path)
        val out = ArrayList<Float>()
        fun mid(a: Int, b: Int) = floatArrayOf((p[a * 2] + p[b * 2]) / 2f, (p[a * 2 + 1] + p[b * 2 + 1]) / 2f)
        fun quad(from: FloatArray, cx: Float, cy: Float, to: FloatArray) {
            for (s in 1..steps) {
                val t = s / steps.toFloat(); val u = 1f - t
                out += u * u * from[0] + 2f * u * t * cx + t * t * to[0]
                out += u * u * from[1] + 2f * u * t * cy + t * t * to[1]
            }
        }
        if (path.closed) {
            var from = mid(n - 1, 0); out += from[0]; out += from[1]
            for (i in 0 until n) { val to = mid(i, (i + 1) % n); quad(from, p[i * 2], p[i * 2 + 1], to); from = to }
        } else {
            var from = floatArrayOf(p[0], p[1]); out += from[0]; out += from[1]
            for (i in 1 until n - 1) { val to = mid(i, i + 1); quad(from, p[i * 2], p[i * 2 + 1], to); from = to }
            out += p[(n - 1) * 2]; out += p[(n - 1) * 2 + 1]
        }
        return out.toFloatArray()
    }
}

/** Builds a stamp's lines in its 100 x 100 box. Angles are in degrees, clockwise from the right (y points down). */
class StampBuilder {
    val paths = mutableListOf<Stamps.Path>()

    /** Straight segments through the points. */
    fun line(vararg p: Float) { paths += Stamps.Path(p) }
    /** A closed outline with corners. */
    fun shape(vararg p: Float) { paths += Stamps.Path(p, closed = true) }
    /** A smooth open line through the points. */
    fun curve(vararg p: Float) { paths += Stamps.Path(p, smooth = true) }
    /** A smooth closed outline through the points. */
    fun blob(vararg p: Float) { paths += Stamps.Path(p, closed = true, smooth = true) }
    /** A dashed line with corners (hidden edges, guides). */
    fun dashed(vararg p: Float) { paths += Stamps.Path(p, dashed = true) }
    /** A smooth dashed line. */
    fun dashedCurve(vararg p: Float) { paths += Stamps.Path(p, dashed = true, smooth = true) }

    fun rect(x: Float, y: Float, w: Float, h: Float, dashed: Boolean = false) {
        paths += Stamps.Path(floatArrayOf(x, y, x + w, y, x + w, y + h, x, y + h), closed = true, dashed = dashed)
    }

    fun roundRect(x: Float, y: Float, w: Float, h: Float, r: Float) {
        val k = minOf(r, w / 2f, h / 2f)
        val out = ArrayList<Float>()
        fun corner(cx: Float, cy: Float, from: Float) { arcPoints(cx, cy, k, k, from, from + 90f, 6).forEach { out += it } }
        corner(x + w - k, y + k, 270f); corner(x + w - k, y + h - k, 0f); corner(x + k, y + h - k, 90f); corner(x + k, y + k, 180f)
        paths += Stamps.Path(out.toFloatArray(), closed = true)
    }

    fun circle(cx: Float, cy: Float, r: Float, dashed: Boolean = false) = ellipse(cx, cy, r, r, dashed)

    fun ellipse(cx: Float, cy: Float, rx: Float, ry: Float, dashed: Boolean = false) {
        val steps = (max(rx, ry) * 1.6f).toInt().coerceIn(12, 64)
        val points = arcPoints(cx, cy, rx, ry, 0f, 360f, steps)
        paths += Stamps.Path(points.copyOf(points.size - 2), closed = true, dashed = dashed)
    }

    /** Part of an ellipse from [from] to [to] degrees. */
    fun arc(cx: Float, cy: Float, rx: Float, ry: Float, from: Float, to: Float, dashed: Boolean = false) {
        val steps = (max(rx, ry) * kotlin.math.abs(to - from) / 220f).toInt().coerceIn(4, 64)
        paths += Stamps.Path(arcPoints(cx, cy, rx, ry, from, to, steps), dashed = dashed)
    }

    /** A small round dot, drawn as a tight circle. */
    fun dot(cx: Float, cy: Float, r: Float = 1.2f) = circle(cx, cy, r)

    /** A line from x1, y1 to x2, y2 with an open head of [head] units at the end. */
    fun arrow(x1: Float, y1: Float, x2: Float, y2: Float, head: Float = 5f) {
        line(x1, y1, x2, y2)
        val dx = x2 - x1; val dy = y2 - y1; val length = kotlin.math.hypot(dx, dy).coerceAtLeast(1e-3f)
        val ux = dx / length; val uy = dy / length
        line(x2 - ux * head - uy * head * .55f, y2 - uy * head + ux * head * .55f, x2, y2, x2 - ux * head + uy * head * .55f, y2 - uy * head - ux * head * .55f)
    }

    private fun arcPoints(cx: Float, cy: Float, rx: Float, ry: Float, from: Float, to: Float, steps: Int): FloatArray {
        val out = FloatArray((steps + 1) * 2)
        for (i in 0..steps) {
            val a = (from + (to - from) * i / steps) * PI / 180.0
            out[i * 2] = cx + rx * cos(a).toFloat(); out[i * 2 + 1] = cy + ry * sin(a).toFloat()
        }
        return out
    }
}

/** A stamp built with [StampBuilder]. */
fun stamp(id: String, group: String, build: StampBuilder.() -> Unit): Stamps.Stamp = Stamps.Stamp(id, group, StampBuilder().apply(build).paths)
