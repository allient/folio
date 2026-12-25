package com.allient.folio

import android.os.Handler
import android.os.Looper
import com.allient.folio.spatial.BoxOf
import com.allient.folio.spatial.RTree
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min

/**
 * The strokes of one page in an R-tree, so tools that look for strokes near a point (the eraser, connectors, the lasso,
 * fill, scribble, taps) ask the tree instead of walking every stroke of the page: that walk froze pages holding months
 * of ink (ANRs on 1.0.38, `investigations/heavy-page-anr.md`). Boxes are the strokes' own [InkStroke.bounds], in page
 * fractions.
 *
 * Building the tree for a big page takes a moment (about 0.1 s for 10,000 strokes on a tablet), more than one walk over
 * the page, so [prepare] builds it on a worker from the page as it was, and until it is [ready] tools walk the page as
 * before. Once built, the index follows the page: strokes are immutable, so [sync] compares the new list with the one it
 * last saw by reference, from both ends, and adds or removes only the strokes in between; given the same list it does
 * nothing. Everything but the worker's build runs on the main thread, like the canvas.
 */
internal class StrokeIndex : ConnectorIndex {
    private object StrokeBox : BoxOf<InkStroke> {
        override fun minX(item: InkStroke) = item.bounds.left
        override fun minY(item: InkStroke) = item.bounds.top
        override fun maxX(item: InkStroke) = item.bounds.right
        override fun maxY(item: InkStroke) = item.bounds.bottom
    }

    private var tree = newTree()
    private var indexed: List<InkStroke>? = null
    private var building = false
    private var generation = 0

    /** Whether the tree is built: queries through it are cheap, and [sync] only edits it. */
    override val ready get() = indexed != null

    /** The widest stroke indexed since the last build (never smaller than the widest one held), in 600-unit page widths. */
    var maxWidth = 0f
        private set

    /**
     * Starts building the tree on a worker when the page is big enough to be worth it and nothing is built or building.
     * The page must not change under the worker: pass the canvas's own immutable list.
     */
    fun prepare(strokes: List<InkStroke>) {
        if (ready || building || strokes.size < MIN_STROKES) return
        building = true
        val started = generation
        worker.execute {
            val built = try { build(strokes) } catch (_: Throwable) { null }
            main.post {
                building = false
                // Not if the page was let go of meanwhile, or the eraser built the tree itself.
                if (built != null && started == generation && !ready) {
                    tree = built.first; maxWidth = built.second; indexed = strokes
                }
            }
        }
    }

    /** Makes the index hold exactly [strokes] (strokes without points are left out: no tool can touch them). */
    override fun sync(strokes: List<InkStroke>) {
        val old = indexed
        if (strokes === old) return
        if (old == null) { adopt(strokes); return }
        // Both ends of the page are usually the same strokes: an added stroke goes at the end, an erased one leaves a gap.
        var head = 0
        val shorter = min(old.size, strokes.size)
        while (head < shorter && old[head] === strokes[head]) head++
        var tail = 0
        while (tail < shorter - head && old[old.size - 1 - tail] === strokes[strokes.size - 1 - tail]) tail++
        val removed = old.size - head - tail
        val added = strokes.size - head - tail
        // Most of the page changed (another page, or strokes moved in front): building the tree again is faster.
        if (removed + added > max(64, strokes.size / 2)) { adopt(strokes); return }
        for (i in head until old.size - tail) tree.remove(old[i])
        for (i in head until strokes.size - tail) strokes[i].let { if (it.points.isNotEmpty()) { tree.insert(it); maxWidth = max(maxWidth, it.width) } }
        indexed = strokes
    }

    /**
     * Records an edit the caller made itself: [result] is the new page, made from the list last synced by taking out
     * [removed] and putting in [added]. Cheaper than [sync] when the edit is spread over the page.
     */
    fun replaced(result: List<InkStroke>, removed: Collection<InkStroke>, added: Collection<InkStroke>) {
        for (stroke in removed) tree.remove(stroke)
        for (stroke in added) if (stroke.points.isNotEmpty()) { tree.insert(stroke); maxWidth = max(maxWidth, stroke.width) }
        indexed = result
    }

    /** The widest stroke of [strokes], in 600-unit page widths: from the index when it is ready, else looked for. */
    fun widest(strokes: List<InkStroke>): Float = if (ready) { sync(strokes); maxWidth } else strokes.maxOfOrNull { it.width } ?: 0f

    /** The synced strokes whose boxes meet the box (page fractions), in no particular order. */
    override fun near(left: Float, top: Float, right: Float, bottom: Float): List<InkStroke> = tree.search(left, top, right, bottom)

    /**
     * The strokes of [strokes] whose boxes meet the box (page fractions) grown by [padding], in page order: through the
     * tree when it is ready, else by looking at every stroke's box.
     */
    override fun near(strokes: List<InkStroke>, left: Float, top: Float, right: Float, bottom: Float, padding: Float): List<InkStroke> {
        val l = left - padding; val t = top - padding; val r = right + padding; val b = bottom + padding
        if (!ready) return strokes.filter { s -> s.points.isNotEmpty() && s.bounds.let { it.left <= r && it.right >= l && it.top <= b && it.bottom >= t } }
        sync(strokes)
        val found = tree.search(l, t, r, b)
        if (found.size <= 1) return found
        return inPageOrder(strokes, found)
    }

    /** Lets go of the page's strokes; a build still running is dropped when it ends. */
    fun clear() {
        generation++; tree = newTree(); indexed = null; maxWidth = 0f
    }

    private fun adopt(strokes: List<InkStroke>) {
        val (built, width) = build(strokes)
        tree = built; maxWidth = width; indexed = strokes
    }

    companion object {
        /** Below this, walking the page is as fast as asking a tree. */
        const val MIN_STROKES = 256
        private val worker: Executor = Executors.newSingleThreadExecutor { Thread(it, "folio-stroke-index").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
        private val main by lazy { Handler(Looper.getMainLooper()) }

        private fun newTree() = RTree(StrokeBox, same = { a, b -> a === b })

        private fun build(strokes: List<InkStroke>): Pair<RTree<InkStroke>, Float> {
            val items = strokes.filter { it.points.isNotEmpty() }
            return newTree().apply { load(items) } to (items.maxOfOrNull { it.width } ?: 0f)
        }

        /** [found] (strokes of [strokes]) in the order they have on the page. */
        private fun inPageOrder(strokes: List<InkStroke>, found: List<InkStroke>): List<InkStroke> {
            val result = ArrayList<InkStroke>(found.size)
            if (found.size <= 16) {
                val wanted = found.toTypedArray()
                for (stroke in strokes) for (w in wanted) if (w === stroke) { result.add(stroke); break }
            } else {
                val wanted: MutableSet<InkStroke> = Collections.newSetFromMap(IdentityHashMap())
                wanted += found
                for (stroke in strokes) if (stroke in wanted) result.add(stroke)
            }
            return result
        }
    }
}
