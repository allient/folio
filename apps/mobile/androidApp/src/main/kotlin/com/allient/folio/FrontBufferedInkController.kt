package com.allient.folio

import android.graphics.Matrix
import android.os.Build
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.RequiresApi
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.authoring.InProgressStrokesFinishedListener
import androidx.ink.authoring.InProgressStrokesView
import androidx.ink.brush.InputToolType
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInput

/** UI-thread adapter: only accepted, pressure-remapped document points enter Ink authoring. */
@RequiresApi(29)
internal class FrontBufferedInkController(
    private val host: FrameLayout,
    private val engine: JetpackInkEngine,
    private val onVisibilityChanged: () -> Unit,
) {
    private var authoring: InProgressStrokesView? = null
    private var active: InProgressStrokeId? = null
    private var lastPoint: InkPoint? = null
    private var activeStyle: BrushStyle? = null
    private val batch = MutableStrokeInputBatch()
    private val transform = Matrix()
    private val pending = linkedMapOf<InProgressStrokeId, InkStroke>()
    private var attached = false
    val hasActive: Boolean get() = active != null
    val hasPending: Boolean get() = pending.isNotEmpty()
    /** Strokes the page must not draw yet: see-through ink would look darker while the wet layer still shows it too. */
    fun isPending(modelId: String) = pending.values.any { it.id == modelId && !overlaps(it) }

    private fun overlaps(stroke: InkStroke) = android.graphics.Color.alpha(stroke.color) == 255

    private val finished = object : InProgressStrokesFinishedListener {
        override fun onStrokesFinished(strokes: Map<InProgressStrokeId, Stroke>) {
            val view = authoring ?: return
            if (!attached) return
            var reveal = false
            for ((id, stroke) in strokes) pending.remove(id)?.let { source ->
                if (!overlaps(source)) { engine.cacheCompleted(source, stroke); reveal = true }
            }
            // Reveal translucent strokes and remove their wet-layer copies in the SAME UI loop, as
            // required by Ink's handoff contract. The page already shows the opaque ones.
            if (reveal) onVisibilityChanged()
            view.removeFinishedStrokes(strokes.keys)
        }
    }

    fun attach() {
        attached = true
        createAuthoring()
    }

    private fun createAuthoring() {
        val view = InProgressStrokesView(host.context).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            isClickable = false
            addFinishedStrokesListener(finished)
        }
        authoring = view
        // Leave Ink's low-latency helper selection automatic. Do not set restricted
        // useHighLatencyRenderHelper, handoffDebounceTimeMs, flush, or sync APIs.
        host.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        view.post { if (attached && authoring === view && view.isAttachedToWindow) view.eagerInit() }
    }

    // Ink units of the stroke being written: the page's own height on a wide page (JetpackInkEngine.heightUnits).
    private var heightUnits = JetpackInkEngine.DOCUMENT_HEIGHT

    private fun input(point: InkPoint, style: BrushStyle): StrokeInput = StrokeInput.create(
        x = point.x * JetpackInkEngine.DOCUMENT_WIDTH,
        y = point.y * heightUnits,
        elapsedTimeMillis = point.elapsedMillis,
        toolType = InputToolType.STYLUS,
        pressure = pressure(point, style),
    )

    private fun pressure(point: InkPoint, style: BrushStyle) =
        engine.inputPressure(point, style)

    fun append(point: InkPoint, style: BrushStyle, width: Int, height: Int, zoom: Float, panX: Float, panY: Float) {
        val view = checkNotNull(authoring)
        val id = active
        if (id == null) {
            heightUnits = JetpackInkEngine.heightUnits(width.toFloat(), height.toFloat())
            transform.setScale(width / JetpackInkEngine.DOCUMENT_WIDTH * zoom, height / heightUnits * zoom)
            transform.postTranslate(panX, panY)
            // Start/finish inputs are owned by Ink's render-thread queue: don't mutate them.
            active = view.startStroke(input(point, style), engine.brushFor(style), transform)
            activeStyle = style
            view.post {
                if (attached && authoring === view) android.util.Log.i("FolioInk",
                    "Ink authoring: API=${Build.VERSION.SDK_INT}; surfaceAttached=${hasSurface(view)}; filteredInput=true")
            }
        } else {
            batch.clear()
            batch.add(InputToolType.STYLUS, point.x * JetpackInkEngine.DOCUMENT_WIDTH,
                point.y * heightUnits, point.elapsedMillis, pressure = pressure(point, style))
            // Ink copies the batch into its input queue before returning.
            view.addToStroke(batch, id)
        }
        lastPoint = point
    }

    fun finish(source: InkStroke) {
        val id = active ?: return
        val last = checkNotNull(lastPoint)
        val style = checkNotNull(activeStyle)
        pending[id] = source
        active = null; lastPoint = null; activeStyle = null
        // Last accepted sample only. No fabricated nib-lift coordinate or zero-pressure tail.
        val end = input(last, style)
        val view = authoring
        // Finishing makes Ink hide the wet layer, and some phones show that a few frames before the page with the saved
        // stroke, so the stroke blinked (issue #33). The page draws opaque ink at once and the wet copy stays a little longer.
        if (!overlaps(source)) view?.finishStroke(end, id)
        else host.postDelayed({ if (view != null && authoring === view && id in pending) view.finishStroke(end, id) }, HANDOFF_OVERLAP_MS)
        onVisibilityChanged()
    }

    fun cancelActive() {
        active?.let { authoring?.cancelStroke(it) }
        active = null; lastPoint = null; activeStyle = null
    }

    fun reconcile(strokes: List<InkStroke>) {
        if (pending.values.any { source -> strokes.none { it.id == source.id && it == source } }) reset()
    }

    /** Viewport/tool/document edits use the already persisted vectors instead of stale wet ink. */
    fun reset() {
        if (!hasActive && !hasPending) return
        cancelActive()
        pending.clear()
        val old = authoring
        old?.removeFinishedStrokesListener(finished)
        authoring = null
        if (old != null) host.removeView(old)
        if (attached) createAuthoring()
        onVisibilityChanged()
    }

    fun detach() {
        attached = false
        cancelActive(); pending.clear()
        val view = authoring
        view?.removeFinishedStrokesListener(finished)
        authoring = null
        if (view != null) host.removeView(view)
        onVisibilityChanged()
    }

    private companion object {
        /** Longer than the frames the page needs to reach the screen, at any refresh rate. */
        const val HANDOFF_OVERLAP_MS = 100L
    }

    private fun hasSurface(view: View): Boolean = view is SurfaceView ||
        (view is ViewGroup && (0 until view.childCount).any { hasSurface(view.getChildAt(it)) })
}
