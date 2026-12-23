package com.allient.folio

/** Pen ink chosen in Arrange together with objects: what Android's lasso, Select all and Tag selection do. */

private fun NotebookPage.penInk(): List<InkStroke> {
    val fixed = hiddenLayers() + lockedLayers()
    return strokes.filter { !isDrawnShape(it) && it.layerId !in fixed && it.points.isNotEmpty() }
}

/** Which of [ids] are pen strokes that can be changed. */
fun IosLibrary.penInk(noteId: String, pageId: String, ids: List<String>): List<String> {
    if (ids.isEmpty()) return emptyList()
    val chosen = ids.toSet()
    return pageOf(noteId, pageId)?.penInk().orEmpty().filter { it.id in chosen }.map { it.id }
}

fun IosLibrary.allPenInk(noteId: String, pageId: String): List<String> = pageOf(noteId, pageId)?.penInk().orEmpty().map { it.id }

/** The pen strokes a loop touches: [loop] is x, y, x, y… in page fractions. */
fun IosLibrary.penInkInside(noteId: String, pageId: String, loop: FloatArray): List<String> {
    if (loop.size < 6) return emptyList()
    val xs = FloatArray(loop.size / 2) { loop[it * 2] }
    val ys = FloatArray(xs.size) { loop[it * 2 + 1] }
    val left = xs.min(); val right = xs.max(); val top = ys.min(); val bottom = ys.max()
    return pageOf(noteId, pageId)?.penInk().orEmpty().filter { stroke ->
        val box = stroke.bounds
        box.right >= left && box.left <= right && box.bottom >= top && box.top <= bottom && stroke.points.any { insideLoop(xs, ys, it.x, it.y) }
    }.map { it.id }
}

/** Whether a point is inside a loop, for the middle of an object. */
fun loopHolds(loop: FloatArray, x: Float, y: Float): Boolean =
    loop.size >= 6 && insideLoop(FloatArray(loop.size / 2) { loop[it * 2] }, FloatArray(loop.size / 2) { loop[it * 2 + 1] }, x, y)

private fun insideLoop(xs: FloatArray, ys: FloatArray, x: Float, y: Float): Boolean {
    var inside = false
    var last = xs.lastIndex
    for (at in xs.indices) {
        if ((ys[at] > y) != (ys[last] > y) && x < (xs[last] - xs[at]) * (y - ys[at]) / (ys[last] - ys[at]) + xs[at]) inside = !inside
        last = at
    }
    return inside
}

/** The box around the pen strokes among [ids] as left, top, right, bottom in page fractions; empty when there are none. */
fun IosLibrary.penInkBox(noteId: String, pageId: String, ids: List<String>): List<Float> {
    val chosen = ids.toSet()
    val ink = pageOf(noteId, pageId)?.penInk().orEmpty().filter { it.id in chosen }
    if (ink.isEmpty()) return emptyList()
    return listOf(ink.minOf { it.bounds.left }, ink.minOf { it.bounds.top }, ink.maxOf { it.bounds.right }, ink.maxOf { it.bounds.bottom })
}

fun IosLibrary.tagInk(noteId: String, pageId: String, ids: List<String>, tag: String) {
    val chosen = ids.toSet()
    if (tag.isBlank()) return
    editPage(noteId, pageId) { page -> page.copy(strokes = page.strokes.map { if (it.id in chosen) it.copy(tags = (it.tags + tag.trim()).distinct()) else it }) }
}

/** Grows or shrinks everything in [ids] about the middle ([x], [y]) of the group, ink width included. */
fun IosLibrary.scaleGroup(noteId: String, pageId: String, ids: List<String>, factor: Float, x: Float, y: Float) = editLinked(noteId, pageId, ids.toSet()) { page ->
    val chosen = ids.toSet()
    fun across(value: Float) = x + (value - x) * factor
    fun down(value: Float) = y + (value - y) * factor
    page.copy(
        strokes = page.strokes.map { if (it.id !in chosen) it else it.copy(width = (it.width * factor).coerceIn(.01f, 256f), points = it.points.map { p -> p.copy(x = across(p.x), y = down(p.y)) }) },
        texts = page.texts.map { if (it.id !in chosen) it else it.copy(x = across(it.x), y = down(it.y), size = (it.size * factor).coerceIn(6f, maxOf(400f, it.size)), boxWidth = if (it.kind == "plain") it.boxWidth else (it.boxWidth * factor).coerceIn(.08f, 1f)) },
        images = page.images.map { if (it.id !in chosen) it else it.copy(x = across(it.x), y = down(it.y), width = it.width * factor, height = it.height * factor) },
        blocks = page.blocks.map { if (it.id !in chosen) it else it.copy(x = across(it.x), y = down(it.y), width = it.width * factor, height = it.height * factor) })
}
