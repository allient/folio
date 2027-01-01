package com.allient.folio

import kotlin.math.max

/** The written word around a pen stroke: what a person means when they hold a finger on one letter of it (issue #60). */
object InkWord {
    /**
     * The ids of the strokes that stand together with [hit] on its line, [hit] among them. [strokes] are the handwriting near it;
     * [tall] is the page's height divided by its width.
     */
    fun around(hit: InkStroke, strokes: List<InkStroke>, tall: Float): Set<String> {
        fun high(stroke: InkStroke) = (stroke.bounds.bottom - stroke.bounds.top) * tall
        val start = hit.bounds
        // The height of the writing: a dot or a dash alone says nothing about it, so its neighbours do.
        val near = strokes.filter { val b = it.bounds; b.bottom >= start.top - .01f && b.top <= start.bottom + .01f && b.right >= start.left - .08f && b.left <= start.right + .08f }
        val line = max(high(hit), near.map(::high).sorted().let { if (it.isEmpty()) 0f else it[it.size / 2] }).coerceIn(.008f, .15f)
        val across = line * GAP
        val word = mutableListOf(hit); var left = strokes.filter { it.id != hit.id && high(it) <= line * 3f }; var at = 0
        while (at < word.size) {
            val from = word[at++]; val box = from.bounds
            val (joined, others) = left.partition {
                // A dot or an accent stands off its letter; whole letters that far apart are on two lines.
                val along = line * (if (minOf(high(it), high(from)) < line * .4f) .4f else .1f) / tall
                val b = it.bounds; b.left <= box.right + across && b.right >= box.left - across && b.top <= box.bottom + along && b.bottom >= box.top - along
            }
            word += joined; left = others
        }
        return word.mapTo(mutableSetOf()) { it.id }
    }

    /** The space that ends a word, in heights of its letters. */
    private const val GAP = .4f
}
