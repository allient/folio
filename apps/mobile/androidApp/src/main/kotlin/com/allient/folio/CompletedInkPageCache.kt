package com.allient.folio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RenderNode
import androidx.annotation.RequiresApi
import java.io.File

/** Retained drawing commands in small blocks: adding ink re-records only its tail block. */
@RequiresApi(29)
internal class CompletedInkPageCache {
    private data class Block(val source: Any, val node: RenderNode)
    private val blocks = mutableMapOf<String, Block>()
    private var commands: List<RenderNode?> = emptyList()
    // The page below and above the live stroke, each flattened into one texture: a dense page of textured ink is
    // rasterised once per change instead of on every frame. Only when not zoomed in (a texture would blur). The texture is
    // drawn at the zoom it was recorded at (`layerScale`): a zoomed-out page made at full size and then shrunk lost
    // pieces of its thin lines (issue #33), and a zoomed-out map costs one texture per frame while panning and pinching.
    private var layers: List<RenderNode?> = emptyList()
    // Nodes with highlighter ink above the live stroke: multiplied with the page under them, so never in a texture of their own.
    private var tinting: Set<RenderNode> = emptySet()
    private var layerScale = 1f
    // The layers' top left corner, in whole layer pixels: on a whole screen pixel the texture is copied, not blurred.
    private var layerLeft = 0
    private var layerTop = 0
    private var revision = -1L
    private var width = 0
    private var height = 0
    private var zoom = -1f
    private var extent = android.graphics.Rect()
    // On a big infinite canvas only this window around the view is recorded, so a zoom or a pan costs what is near the view.
    private var window: android.graphics.RectF? = null

    fun draw(canvas: Canvas, page: NotebookPage, contentRevision: Long, w: Int, h: Int, scale: Float,
             images: Map<String, Bitmap>, filesDir: File, ink: JetpackInkEngine, activeLayerId: String,
             live: (Canvas) -> Unit, unbounded: Boolean = false, visible: android.graphics.RectF? = null,
             sharp: Map<String, PicturePart> = emptyMap(), ground: HighlightGround = HighlightGround(page) { PictureTone.dark(images[it.path]) }) {
        // While a pinch is on, the view is not given: the window stays and the picture is only scaled.
        val culling = unbounded && page.strokes.size >= CULL_MIN_STROKES && (visible != null || window != null)
        val nextWindow = if (!culling) null else if (visible != null) recordingWindow(visible, window) else window
        if (nextWindow != window || revision != contentRevision || width != w || height != h || zoom != scale || blocks.values.any { !it.node.hasDisplayList() } ||
            layers.any { it != null && !it.hasDisplayList() }) {
            // A render node clips to its bounds, so on the infinite canvas they cover all content, not just the first sheet.
            val nextExtent = if (!unbounded) android.graphics.Rect(0, 0, w, h) else worldContentBounds(page).let { b ->
                val pad = w * .05f
                android.graphics.Rect(minOf(0f, b.left * w - pad).toInt(), minOf(0f, b.top * h - pad).toInt(),
                    maxOf(w.toFloat(), b.right * w + pad).toInt() + 1, maxOf(h.toFloat(), b.bottom * h + pad).toInt() + 1)
            }.let { whole ->
                // With a window, only that part of the content is recorded (never an empty box: a render node needs some size).
                if (nextWindow == null) whole else android.graphics.Rect(Math.floor(nextWindow.left.toDouble()).toInt(), Math.floor(nextWindow.top.toDouble()).toInt(),
                    Math.ceil(nextWindow.right.toDouble()).toInt(), Math.ceil(nextWindow.bottom.toDouble()).toInt()).let { box ->
                    if (box.intersect(whole)) box else android.graphics.Rect(box.left, box.top, box.left + 1, box.top + 1)
                }
            }
            window = nextWindow
            val dimensionsChanged = width != w || height != h || zoom != scale || nextExtent != extent
            extent = nextExtent
            val next = mutableListOf<RenderNode?>()
            val used = mutableSetOf<String>()
            val nextTinting = mutableSetOf<RenderNode>()
            fun record(key: String, source: Any, draw: (Canvas) -> Unit) {
                used += key
                val previous = blocks[key]
                val node = previous?.node ?: RenderNode("Folio $key")
                if (dimensionsChanged || previous?.source != source || !node.hasDisplayList()) {
                    node.setPosition(extent)
                    val recording = node.beginRecording(extent.width(), extent.height())
                    try { recording.translate(-extent.left.toFloat(), -extent.top.toFloat()); draw(recording) } finally { node.endRecording() }
                    blocks[key] = Block(source, node)
                }
                next += node
            }
            // The whole recording runs on the main thread: a page of very dense spray is drawn lighter past a dab budget.
            ink.sprayDabBudget = SPRAY_DAB_BUDGET
            try {
            record("paper", page.template to page.paperColor) { target ->
                NotebookRenderer.drawPage(target, page.copy(layers = emptyList(), strokes = emptyList(), texts = emptyList(), images = emptyList(), blocks = emptyList()), w, h, filesDir, allowImageDecode = false)
            }
            for (layer in page.layers) {
                if (!layer.visible) continue
                // Objects under the ink, back to front (see PageOrder).
                val layerObjects = PageOrder.objects(page, layer.id)
                val below = layerObjects.filter { PageOrder.z(it) < PageOrder.INK }
                if (below.isNotEmpty()) record("${layer.id}/below", Triple(below, images, sharp)) { target ->
                    NotebookRenderer.drawPage(target, page.copy(layers = listOf(layer), strokes = emptyList(), images = below.filterIsInstance<InkImage>(),
                        blocks = below.filterIsInstance<InkBlock>(), texts = below.filterIsInstance<InkText>()), w, h, filesDir,
                        allowImageDecode = false, imageBitmaps = images, drawBackground = false, covers = false, sharp = sharp)
                }
                val layerStrokes = page.strokes.filter { it.layerId == layer.id }
                // With a window: how big a stroke has to look to get its full shape (see detailCutoff).
                val cutoff = if (window == null) 0f else detailCutoff(layerStrokes.filter { strokeInView(it, extent, w.toFloat(), h.toFloat()) }
                    .map { strokeScreenSize(it, w.toFloat(), h.toFloat(), scale) }, FULL_DETAIL_MAX)
                layerStrokes.chunked(32).forEachIndexed { index, strokes ->
                    val multiplied = strokes.filterTo(HashSet()) { ground.multiplies(it) }.mapTo(HashSet()) { it.id }
                    if (window == null) {
                        record("${layer.id}/ink/$index", strokes to multiplied) { target ->
                            NotebookRenderer.drawStrokes(target, strokes, w.toFloat(), h.toFloat(), { it.id in multiplied }) { NotebookRenderer.drawStroke(target, it, w.toFloat(), h.toFloat(), ink, scale) }
                        }
                    } else {
                        // Only the ink in the window, and ink too small to see is left out or drawn simply: nothing else is worth the time.
                        val near = strokes.filter { strokeInView(it, extent, w.toFloat(), h.toFloat()) && strokeScreenSize(it, w.toFloat(), h.toFloat(), scale) >= INVISIBLE_PIXELS }
                        if (near.isNotEmpty()) record("${layer.id}/ink/$index", listOf(near, extent, cutoff, multiplied)) { target ->
                            NotebookRenderer.drawStrokes(target, near, w.toFloat(), h.toFloat(), { it.id in multiplied }) { stroke ->
                                if (strokeScreenSize(stroke, w.toFloat(), h.toFloat(), scale) < cutoff) SimpleInk.draw(target, stroke, w.toFloat(), h.toFloat(), scale)
                                else NotebookRenderer.drawStroke(target, stroke, w.toFloat(), h.toFloat(), ink, scale)
                            }
                        }
                    }
                    if (multiplied.isNotEmpty()) blocks["${layer.id}/ink/$index"]?.takeIf { "${layer.id}/ink/$index" in used }?.let { nextTinting += it.node }
                }
                if (layer.id == activeLayerId) next += null // live ink below this layer's text
                val above = layerObjects.filter { PageOrder.z(it) >= PageOrder.INK }
                if (above.isNotEmpty()) record("${layer.id}/above", Triple(above, images, sharp)) { target ->
                    NotebookRenderer.drawPage(target, page.copy(layers = listOf(layer), strokes = emptyList(), images = above.filterIsInstance<InkImage>(),
                        blocks = above.filterIsInstance<InkBlock>(), texts = above.filterIsInstance<InkText>()), w, h, filesDir,
                        allowImageDecode = false, imageBitmaps = images, drawBackground = false, covers = false, sharp = sharp)
                }
            }
            } finally { ink.sprayDabBudget = NaturalMediaRenderer.UNLIMITED }
            val iterator = blocks.iterator()
            while (iterator.hasNext()) { val entry = iterator.next(); if (entry.key !in used) { entry.value.node.discardDisplayList(); iterator.remove() } }
            commands = next; revision = contentRevision; width = w; height = h; zoom = scale
            layers.forEach { if (it != null && it !in tinting) it.discardDisplayList() }; tinting = nextTinting
            layerScale = if (unbounded) scale else minOf(scale, 1f)
            layerLeft = kotlin.math.floor(extent.left * layerScale).toInt(); layerTop = kotlin.math.floor(extent.top * layerScale).toInt()
            val layerWidth = kotlin.math.ceil(extent.right * layerScale).toInt() - layerLeft; val layerHeight = kotlin.math.ceil(extent.bottom * layerScale).toInt() - layerTop
            layers = if (scale > 1.01f || (unbounded && (layerWidth > MAX_LAYER_SIDE || layerHeight > MAX_LAYER_SIDE ||
                    layerWidth.toLong() * layerHeight > (if (window != null) 5L else 2L) * w * h))) emptyList()
                else flatten(next, layerWidth, layerHeight)
        }
        if (layers.isEmpty()) { for (node in commands) if (node == null) live(canvas) else canvas.drawRenderNode(node); return }
        for (node in layers) if (node == null) live(canvas) else if (node in tinting) canvas.drawRenderNode(node) else {
            canvas.save(); canvas.scale(1f / layerScale, 1f / layerScale); canvas.translate(layerLeft.toFloat(), layerTop.toFloat())
            canvas.drawRenderNode(node); canvas.restore()
        }
    }

    /** Groups the nodes between live-ink markers into one compositing layer each, keeping the markers. */
    private fun flatten(nodes: List<RenderNode?>, w: Int, h: Int): List<RenderNode?> {
        val out = mutableListOf<RenderNode?>()
        var group = mutableListOf<RenderNode>()
        fun close() {
            if (group.isEmpty()) return
            val layer = RenderNode("Folio page layer")
            layer.setPosition(0, 0, w, h)
            val recording = layer.beginRecording(w, h)
            try {
                recording.translate(-layerLeft.toFloat(), -layerTop.toFloat()); recording.scale(layerScale, layerScale)
                group.forEach { recording.drawRenderNode(it) }
            } finally { layer.endRecording() }
            layer.setUseCompositingLayer(true, null)
            out += layer; group = mutableListOf()
        }
        var overPage = false
        for (node in nodes) when {
            node == null -> { close(); out += null; overPage = true }
            overPage && node in tinting -> { close(); out += node }
            else -> group += node
        }
        close()
        return out
    }

    private companion object {
        const val MAX_LAYER_SIDE = 4096
        /**
         * Spray dabs (12 circles each) one page recording may draw before the rest is laid down sparser (see
         * [NaturalMediaRenderer.sprayDabBudget]): 120,000 circles, a tenth of the old 0.2 s measured on a fast machine for 100,000 dabs.
         * It was 100,000, which Play still reported as ANRs of seconds on tablets (1.0.35 to 1.0.47).
         */
        const val SPRAY_DAB_BUDGET = 10_000
    }

    fun release() {
        layers.forEach { it?.discardDisplayList() }; layers = emptyList(); tinting = emptySet()
        blocks.values.forEach { it.node.discardDisplayList() }; blocks.clear(); commands = emptyList(); revision = -1L
    }
}
