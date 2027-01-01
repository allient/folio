package com.allient.folio

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import android.os.Build
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import androidx.compose.ui.geometry.Offset
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/** Distance of the rotation handle above the selection box. */
private const val ROTATE_HANDLE_DP = 40f

/** Buttons of the bar shown next to a selection. Copy, Edit and More are handled by the editor. */
internal enum class CanvasAction(val icon: InkIcon) {
    ToText(InkIcon.ToText), Cut(InkIcon.Cut), Copy(InkIcon.Copy), Paste(InkIcon.Paste), Edit(InkIcon.Rename), MirrorX(InkIcon.FlipHorizontal), MirrorY(InkIcon.FlipVertical),
    RotateLeft(InkIcon.Rotate), Rotate(InkIcon.RotateRight), Fill(InkIcon.Fill), SearchWeb(InkIcon.Web), Arrange(InkIcon.BringFront), Connector(InkIcon.Connector), Words(InkIcon.Text), Straighten(InkIcon.Straighten), Fold(InkIcon.FoldNote), Delete(InkIcon.Trash), More(InkIcon.More);

    /** Clipboard, styling and the full menu live in the editor; the canvas only reports them. */
    val handledByEditor get() = this in setOf(ToText, Cut, Copy, Paste, Edit, Fill, SearchWeb, Arrange, Connector, Words, Straighten, More)
}

/** Where a tap on a note's arrow or on a folded note is not something else. */
private val FOLDING_MODES by lazy { setOf(CanvasMode.Write, CanvasMode.Lasso, CanvasMode.MoveSelection, CanvasMode.Pan, CanvasMode.Objects) }

internal enum class CanvasMode { Write, Lasso, MoveSelection, Shape, Pan, FreeZoom, Fill, Objects, ColorPicker, ZoomWindow, Cover }
/** Smart takes whole strokes, Freeform (**Exact area**) just what is in the loop, cutting the ink that crosses it. */
internal enum class LassoKind { Smart, Freeform, Rectangle;
    fun save(preferences: android.content.SharedPreferences) = preferences.edit().putString("lassoKind", name).apply()
    companion object { fun saved(preferences: android.content.SharedPreferences) = entries.firstOrNull { it.name == preferences.getString("lassoKind", "") } ?: Smart }
}
internal enum class EraserMode(val label: String) { Pixel("Pixel Eraser"), Stroke("Stroke Eraser"), Lasso("Lasso Eraser") }

/** A second finger this soon after the first makes the gesture a pinch or a scroll, whatever the first one did. */
private const val PINCH_JOIN_MS = 200L
private const val SHAPE_MIN_DP = 48f
/** An arrow shows what it is by its head, so it may be smaller than the other shapes. */
private const val ARROW_MIN_DP = 32f
/** How long after a line its head may be drawn, to the end of the hold. */
private const val HEAD_AFTER_MS = 5_000L
/** A light touch in a stroke this short, and above this part of the pressure threshold, does not end it. */
private const val LIGHT_MS = 120L
private const val LIGHT_PART = .25f
private const val SCRIBBLE_MIN_DP = 24f
/** Shortest highlighter mark Straight highlighter straightens (a dab stays a dab). */
private const val STRAIGHT_MIN_DP = 16f
/** Scribbling out is for writing pens: pencil, brush or highlighter strokes going back and forth are shading. */
private val SCRIBBLE_PENS = setOf("Pen", "Gel pen", "Fineliner", "Fountain pen")

internal class InkCanvasView(context: Context, onChanged: (List<InkStroke>) -> Unit) : FrameLayout(context), PenPage {
    init {
        setWillNotDraw(false); contentDescription = "Handwriting canvas"; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        setOnDragListener { _, event -> handleImageDrag(event) }
    }

    /**
     * Receives an image dragged from another app (split screen), the page point where it was dropped (0..1) and the
     * page's width/height, so the image keeps its shape whatever the canvas size (split screen makes it short).
     */
    var onImageDrop: ((android.net.Uri, Offset, Float) -> Boolean)? = null

    private fun handleImageDrag(event: android.view.DragEvent): Boolean {
        val receiver = onImageDrop ?: return false
        return when (event.action) {
            android.view.DragEvent.ACTION_DRAG_STARTED -> event.clipDescription?.let { description ->
                (0 until description.mimeTypeCount).any { description.getMimeType(it).startsWith("image/") }
            } == true
            android.view.DragEvent.ACTION_DROP -> {
                val clip = event.clipData ?: return false
                val uri = (0 until clip.itemCount).firstNotNullOfOrNull { clip.getItemAt(it).uri } ?: return false
                // Read access to another app's content URI lasts while the activity lives; the import copies the file.
                context.findActivity()?.requestDragAndDropPermissions(event)
                receiver(uri, position(event.x, event.y), width.toFloat() / documentHeight.coerceAtLeast(1))
            }
            else -> true
        }
    }

    internal var frontInk: FrontBufferedInkController? = null
        private set
    /**
     * A 1-pixel child that draws nothing. Invalidating it makes the window draw a frame without re-recording the page.
     * Ink's wet layer re-sends the same buffer on each move, and some compositors (Galaxy Tab S6 Lite, One UI 5) only
     * show its new content when the window also draws a frame; without one, the stroke appeared only on pen lift.
     */
    private val framePump = View(context).also {
        it.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(it, LayoutParams(1, 1))
    }
    private var backendReported = false
    private val ink = JetpackInkEngine()
    private var segmentStartedAt = 0L
    private var cachedPage: NotebookPage? = null
    private var contentRevision = 0L
    private var pageCommands: CompletedInkPageCache? = null
    private var cancelImageLoad: (() -> Unit)? = null
    private var imageBitmaps: Map<String, android.graphics.Bitmap> = emptyMap()
    /** PDF pages among the pictures, sharp at any zoom. Only the recording of the pictures is made again. */
    private val sharp = SharpPictures(this) { contentRevision++; postInvalidateOnAnimation() }
    // Before each frame, because a page also moves with the list around it, which tells the view nothing.
    private val watchPictures = android.view.ViewTreeObserver.OnPreDrawListener {
        sharp.follow(images, imageBitmaps, panX, panY, width * zoomValue, documentHeight * zoomValue, moving = pinchZoom != null); true
    }
    private var imagePaths: List<String> = emptyList()
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = FolioColors.Selection.toArgb() }
    private val selectionHandleBackground = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val lassoPath = Path()
    private val circledPaint by lazy { Paint().apply { color = selectionPaint.color; alpha = 36; style = Paint.Style.FILL; isAntiAlias = true } }
    private fun contentChanged() { cachedPage = null; contentRevision++; postInvalidateOnAnimation() }
    private var activePoints = mutableListOf<InkPoint>()
    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    // Palm rejection (besides "Write with finger" off): a finger gesture that starts while the pen touches or was just near
    // (touching or hovering) is ignored as a whole, and finger ink drawn just before the pen lands is taken back.
    private val ownProximity = PenProximity()
    private val penProximity get() = penState?.proximity ?: ownProximity
    private var palmGesture = false
    /**
     * Set while the Scroll layout's list scrolls and pinches for the pages (a writing tool is picked): this view then
     * moves nothing vertically itself, shares what it knows of the pen, and lets the list take its finger gestures.
     */
    var penState: DocumentPenState? = null
        set(value) {
            if (field === value) return
            field?.let { it.fingers -= this; if (it.contact === this) it.contact = null }
            field = value; fingersTaken = false; penJoined = false; restartPointer = MotionEvent.INVALID_POINTER_ID
        }
    private var fingersTaken = false
    /** The pen landed on a hand already on this page: nothing but the pen counts until every contact lifts. */
    private var penJoined = false
    /** A pen whose touch-down was mapped through a pinch preview: its stroke starts at its next position. */
    private var restartPointer = MotionEvent.INVALID_POINTER_ID
    override fun cancelFingerGesture() {
        if (fingersTaken) return
        fingersTaken = true
        abortGesture()
    }
    /** Drops whatever the current gesture was doing, unsaved. */
    private fun abortGesture() {
        removeCallbacks(shapeHold); removeCallbacks(eraseHold)
        pinPending = false; removeCallbacks(addPinRunnable)
        activePoints.clear(); ink.clearLive(); if (Build.VERSION.SDK_INT >= 29) frontInk?.cancelActive(); shapeStart = null; shapeEnd = null; lasso.clear(); movingSelection = false
        connect.cancel()
        dragBaseline?.let { strokes = it }; dragBaseline = null; dragPlan = null
        dragTexts?.let { if (it !== textContent) { textContent = it; contentChanged() } }; dragTexts = null
        groupBase?.let { showGroup(it) }; groupBase = null; groupGesture = 0
        val previousObjects = objectsBaseline; objectsBaseline = null
        if (previousObjects != null) { textContent = previousObjects.first; imageContent = previousObjects.second; contentChanged() }
        val previousEdits = editBaseline; editBaseline = null
        if (previousEdits != null) strokes = previousEdits
        lastEraserPoint = null; eraseGesture = false; eraserCursor = null
        draggingObject = false; resizingImage = false; rotatingObject = false; objectHandle = -1; resizingSelection = false; rotatingSelection = false; stretchAxis = 0
        horizontalSwipeTracking = false; horizontalSwipeConsumed = false; endPageDrag(false)
        fingerSwipeActive = false
        activePointerId = MotionEvent.INVALID_POINTER_ID; multitouch = false; postInvalidateOnAnimation()
    }
    /** The pen's part of [onTouchEvent] while the list handles scrolling. True: nothing else is to be done with [event]. */
    private fun shareGesture(state: DocumentPenState, event: MotionEvent, penTouching: Boolean): Boolean {
        val action = event.actionMasked
        val ending = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
        if (action == MotionEvent.ACTION_DOWN) { fingersTaken = false; penJoined = false; restartPointer = MotionEvent.INVALID_POINTER_ID }
        if (!penTouching) {
            if (ending) state.fingers -= this else state.fingers += this
            return fingersTaken || penJoined
        }
        val actingPen = isStylus(event.getToolType(event.actionIndex))
        if (ending || (action == MotionEvent.ACTION_POINTER_UP && actingPen)) { if (state.contact === this) state.contact = null }
        else state.contact = this
        if (actingPen && (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN)) {
            state.takeFingers()
            state.fingers -= this
            if (action == MotionEvent.ACTION_POINTER_DOWN) {
                abortGesture(); fingersTaken = false; penJoined = true
                if (state.displacedDown) { state.displacedDown = false; restartPointer = event.getPointerId(event.actionIndex); return true }
            }
        }
        return false
    }
    private var fingerStroke = false
    /** Small finger strokes and when they ended, so a pen landing right after can take them back as palm marks. */
    private val recentFingerStrokes = ArrayDeque<Pair<String, Long>>()
    /** The stroke the pen wrote last and when it was finished ([headlessBefore]). */
    private var lastWritten: Pair<String, Long>? = null
    private var activeBrush = brushes[0]
    private var gestureMode = CanvasMode.Write
    private var shapeStart: Offset? = null
    private var shapeEnd: Offset? = null
    private val lasso = mutableListOf<Offset>()
    private var editBaseline: List<InkStroke>? = null
    private var lastEraserPoint: Offset? = null
    private var eraseGesture = false
    private var eraserCursor: Offset? = null
    private var movingSelection = false
    private var releaseTap: Offset? = null
    private var resizingSelection = false
    private var rotatingSelection = false
    /** Side handle being dragged: 0 none, 1 width (left/right), 2 height (top/bottom). */
    private var stretchAxis = 0
    private var stretchPivot = 0f
    private var stretchStart = 0f
    private var rotatePivot = Offset.Zero
    private var rotateStartAngle = 0f
    private var resizeVector = Offset.Zero
    private var resizePivot = Offset.Zero
    private var lastPosition = Offset.Zero
    private var panX = 0f
    private var panY = 0f
    private var zoomValue = 1f
    private var freeZoomStart: Offset? = null
    private var freeZoomEnd: Offset? = null
    // --- Study covers (StudyCovers): drawn over the page; while [studying] they hide what is under them until tapped. ---
    var studying = false
        set(value) {
            if (field == value) return
            field = value; coverTap = null
            // A selection made before studying would sit over the covers with its handles and bar.
            if (value) {
                finishGesture()
                if (selectedStrokeIds.isNotEmpty()) { selectedStrokeIds = emptySet(); onSelectionChanged(emptySet()) }
                if (group != null || selectedObjectId != null || selectedBlockId != null) deselectObject()
            }
            postInvalidateOnAnimation()
        }
    /** Covers revealed in this study session; the editor keeps the set so every page view agrees. */
    var revealedCovers: Set<String> = emptySet()
        set(value) { if (field != value) { field = value; postInvalidateOnAnimation() } }
    var onCoverTapped: (String) -> Unit = {}
    /** The cover a flashcard review asks now, drawn marked. */
    var currentCover: String? = null
        set(value) { if (field != value) { field = value; postInvalidateOnAnimation() } }
    /** A cover was dragged out on a layer that is hidden or locked. */
    var onCoverRefused: () -> Unit = {}
    private var coverTap: String? = null
    private var coverTapStart = Offset.Zero
    private var coverStart: Offset? = null
    private var coverEnd: Offset? = null
    private val freeZoomPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = FolioColors.Selection.toArgb(); style = Paint.Style.STROKE; strokeWidth = 2f
        pathEffect = DashPathEffect(floatArrayOf(10f, 6f), 0f)
    }
    private var multitouch = false
    private var previousMultiFocus = Offset.Zero
    private var dragBaseline: List<InkStroke>? = null
    /** The page's strokes in an R-tree for the eraser and connectors, so they do not walk every stroke on each move. */
    internal val strokeIndex = StrokeIndex()

    /**
     * What a selection drag works out once instead of on every move, since neither the page nor the selection changes
     * while it moves: the selection's box, the shapes it snaps to and the connectors that follow it.
     */
    private inner class DragPlan(val baseline: List<InkStroke>, val selection: Set<String>, val pageWidth: Float, val pageHeight: Float) {
        private val moving = baseline.filter { it.id in selection && editable(it.layerId) && it.points.isNotEmpty() }
        val hasSelection = moving.isNotEmpty()
        val minX = moving.minOfOrNull { it.bounds.left } ?: 0f
        val minY = moving.minOfOrNull { it.bounds.top } ?: 0f
        val maxX = moving.maxOfOrNull { it.bounds.right } ?: 0f
        val maxY = moving.maxOfOrNull { it.bounds.bottom } ?: 0f
        val snaps = baseline.any { it.id in selection && it.engine == "shape-v1" && !ShapeConnections.isConnector(it) }
        val snapTargets: List<FloatArray> by lazy {
            baseline.filter { it.id !in selection && it.engine == "shape-v1" && it.points.isNotEmpty() && !ShapeConnections.isConnector(it) &&
                layers.any { l -> l.id == it.layerId && l.visible } }.map { o ->
                floatArrayOf(o.bounds.left * pageWidth, o.bounds.top * pageHeight, o.bounds.right * pageWidth, o.bounds.bottom * pageHeight)
            }
        }
        val connectors: StickyConnectors.Attachments by lazy {
            StickyConnectors.attach(baseline, selection, pageWidth, pageHeight, dp(14f), strokeIndex) { editable(it.layerId) }
        }

        /** Connectors and words that go along ([plain]: the older straight arrows too, for anything but a plain move). */
        fun links(plain: Boolean): ShapeLinks = found[plain] ?: links(selection, baseline, dragTexts ?: texts, plain).also { found[plain] = it }
        private val found = HashMap<Boolean, ShapeLinks>()

        fun fits(baseline: List<InkStroke>) = baseline === this.baseline && selectedStrokeIds === selection &&
            width.toFloat() == pageWidth && documentHeight.toFloat() == pageHeight
    }
    private var dragPlan: DragPlan? = null
    /** The texts as they were when a selection began to move: words on connectors and in shapes go along. */
    private var dragTexts: List<InkText>? = null
    internal val connect = ConnectTool(this)
    internal val pageHeight: Int get() = documentHeight.coerceAtLeast(1)
    internal fun pagePoint(x: Float, y: Float) = position(x, y)
    internal fun visibleLayer(id: String) = layers.any { it.id == id && it.visible }
    internal fun textBox(text: InkText) = textBounds(text).let { androidx.compose.ui.geometry.Rect(it.left, it.top, it.right, it.bottom) }
    /** What is linked to [ids]; with none, the page's connectors can still be read and redrawn through it. */
    internal fun links(ids: Set<String>, among: List<InkStroke> = strokes, words: List<InkText> = texts, plain: Boolean = false) =
        ShapeLinks(among, ids, words, width.toFloat(), pageHeight.toFloat(), dp(14f), infiniteCanvas, strokeIndex.takeIf { among === strokes }, plain,
            { editable(it.layerId) }, { editable(it.layerId) }, ::textBox)
    /** Shows a change of [ConnectTool]; [publishPage] then saves it as one step. */
    internal fun changePage(strokes: List<InkStroke>, texts: List<InkText>, selection: Set<String>) {
        this.strokes = strokes
        if (texts !== textContent) moveWords(texts)
        selectedStrokeIds = selection; postInvalidateOnAnimation()
    }
    internal fun publishPage(textsChanged: Boolean) {
        if (textsChanged) onGroupChanged(strokes, textContent, imageContent, blockContent) else onStrokesChanged(strokes)
        onSelectionChanged(selectedStrokeIds)
    }
    /** Shows [box] (page pixels) when it was added out of view on the infinite canvas. */
    internal fun reveal(box: androidx.compose.ui.geometry.Rect) {
        if (!infiniteCanvas) return
        val margin = dp(72f)
        val left = box.left * zoomValue + panX; val right = box.right * zoomValue + panX
        val top = box.top * zoomValue + panY; val bottom = box.bottom * zoomValue + panY
        if (right > width - margin) panX -= right - width + margin else if (left < margin) panX += margin - left
        if (bottom > height - margin) panY -= bottom - height + margin else if (top < margin) panY += margin - top
        constrainPan(); onZoomChanged(zoomValue); postInvalidateOnAnimation()
    }
    private val lift = DragLift()
    private val lifting get() = dragBaseline != null || connect.pending
    private fun moveWords(words: List<InkText>) {
        val still = lifting && lift.textsChanged(textContent, words)
        textContent = words
        if (still) postInvalidateOnAnimation() else contentChanged()
    }
    /** The selection's [changed] strokes with what is linked to them following, words included. */
    private fun followed(plan: DragPlan, changed: List<InkStroke>, plain: Boolean): List<InkStroke> {
        val links = plan.links(plain)
        if (links.empty) return changed
        val (followed, words) = links.follow(changed)
        if (words !== textContent) moveWords(words)
        return followed
    }
    private fun dragPlanFor(baseline: List<InkStroke>): DragPlan =
        dragPlan?.takeIf { it.fits(baseline) } ?: DragPlan(baseline, selectedStrokeIds, width.toFloat(), documentHeight.toFloat()).also { dragPlan = it }
    /** Alignment guides shown while a dragged shape snaps (ShapeSnap), in page pixels. */
    private var snapGuidesX: List<Float> = emptyList()
    private var snapGuidesY: List<Float> = emptyList()
    private var dragOrigin = Offset.Zero
    private var selectedObjectId: String? = null
    private var selectedObjectIsText = false
    private var draggingObject = false
    private var resizingImage = false
    private var rotatingObject = false
    /** Object frame handle being dragged: 0–3 corners (TL, TR, BR, BL), 4–7 sides (L, R, T, B). */
    private var objectHandle = -1
    private var objectHandleStart = Offset.Zero
    private var objectRotationBase = 0f
    private var objectRotationStart = 0f
    private var resizingTextCard = false
    private var embeddedTouchId: String? = null
    private var embeddedTouchAction = false
    private var embeddedTouchStart = Offset.Zero
    var onEmbeddedAction: (InkText) -> Unit = {}
    private var objectsBaseline: Pair<List<InkText>, List<InkImage>>? = null
    private val selectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = FolioColors.Selection.toArgb(); style = Paint.Style.STROKE; strokeWidth = 2f
        pathEffect = DashPathEffect(floatArrayOf(10f, 6f), 0f)
    }
    private val transformFrame = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = FolioColors.Selection.toArgb(); style = Paint.Style.STROKE }
    private val transformFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    // Set as they are drawn: the bar is part of the interface and follows the theme; the frame lies on the page and does not.
    private val actionBarFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val actionBarBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val actionIconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.8f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val actionPaths by lazy { CanvasAction.entries.associateWith { androidx.core.graphics.PathParser.createPathFromPathData(it.icon.path) } }
    var onCanvasAction: (CanvasAction) -> Unit = {}
    /** Whether the editor's clipboard holds ink, so the bar offers Paste. */
    var canPaste = false
        set(value) { if (field != value) { field = value; invalidate() } }
    private val strokeActions get() = if (connect.connector() != null) listOf(CanvasAction.Connector, CanvasAction.Words, CanvasAction.Copy, CanvasAction.Delete, CanvasAction.More)
        // A shape is not writing: it takes words instead of being read as one.
        else listOfNotNull(if (connect.shape() != null) CanvasAction.Words else CanvasAction.ToText, CanvasAction.Straighten.takeIf { connect.shape() == null }, CanvasAction.Copy, CanvasAction.Paste.takeIf { canPaste },
        CanvasAction.MirrorX, CanvasAction.MirrorY, CanvasAction.RotateLeft, CanvasAction.Rotate, CanvasAction.Fill, CanvasAction.Delete, CanvasAction.More)
    private fun blockActions(block: InkBlock) = if (block.kind == InkBlock.Cover) listOf(CanvasAction.Delete) else if (block.kind == InkBlock.Sticky) listOfNotNull(CanvasAction.Edit, CanvasAction.Fold.takeIf { onNoteFolded != null }, CanvasAction.Arrange, CanvasAction.Delete) else listOf(CanvasAction.Edit, CanvasAction.Fill, CanvasAction.Arrange, CanvasAction.Delete)
    private fun objectActions() = listOfNotNull(CanvasAction.Edit.takeIf { selectedObjectIsText }, CanvasAction.Copy, CanvasAction.Cut,
        CanvasAction.MirrorX, CanvasAction.MirrorY, CanvasAction.RotateLeft, CanvasAction.Rotate, CanvasAction.SearchWeb.takeIf { selectedObjectIsText }, CanvasAction.Arrange, CanvasAction.Delete)
    private val rotateGlyph by lazy { androidx.core.graphics.PathParser.createPathFromPathData(InkIcon.RotateRight.path) }
    private val scaler = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            finishGesture(); resetFrontInk()
            // The page stays recorded at the zoom the pinch started at and is only scaled while the fingers move.
            pinchZoom = zoomValue
            return true
        }
        override fun onScaleEnd(detector: ScaleGestureDetector) { pinchZoom = null; invalidate() }
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            if (pageDragging || multiAxis == 1) return true // a sideways two-finger page drag is not a pinch
            // Shared document zoom: the page list scales itself as one picture (Modifier.documentPinch).
            if (documentZoom) return true
            val previous = zoomValue
            zoomValue = (previous * detector.scaleFactor).coerceIn(minZoom, 5f)
            val factor = zoomValue / previous
            // Scale around the current focal point. Centroid translation is handled
            // independently from MotionEvent below, including when span stays constant.
            panX = detector.focusX - (detector.focusX - panX) * factor
            panY = detector.focusY - (detector.focusY - panY) * factor
            constrainPan(); onZoomChanged(zoomValue); postInvalidateOnAnimation(); return true
        }
    })

    var strokes: List<InkStroke> = emptyList()
        set(value) {
            if (field == value) return
            if (Build.VERSION.SDK_INT >= 29) {
                if (frontInk?.hasActive == true) finishGesture()
                frontInk?.reconcile(value)
            }
            val still = lifting && lift.strokesChanged(field, value)
            field = value
            // While something is dragged the page under it stays as it was recorded (see DragLift).
            if (still) postInvalidateOnAnimation() else contentChanged()
            strokeIndex.prepare(value)
        }
    var brush: BrushStyle = brushes[0]
        set(value) { if (field != value) { finishGesture(); resetFrontInk() }; field = value }
    var threshold: Float = defaultPressureProfile.threshold
    var pressureCurve: ResponseCurve = defaultPressureCurve
    var pressureCurveEnabled: Boolean = true
    var velocityCurveEnabled: Boolean = false
    var velocityCurve: ResponseCurve = defaultVelocityCurve
    var tiltCurveEnabled: Boolean = false
    var tiltCurve: ResponseCurve = defaultTiltCurve
    private var lastSampleTime = 0L
    var onStrokesChanged: (List<InkStroke>) -> Unit = onChanged
    var mode: CanvasMode = CanvasMode.Write
        set(value) { if (field != value) { finishGesture(); resetFrontInk() }; field = value }
    var shapeKind: ShapeKind = ShapeKind.Line
        set(value) { if (field != value) finishGesture(); field = value }
    var shapeFilled: Boolean = false
        set(value) { if (field != value) finishGesture(); field = value }
    var shapeFillColor: Int = Color.WHITE
    var shapeBorderNone: Boolean = false
    var shapeColor: Int = Color.BLACK
        set(value) { if (field != value) { field = value; postInvalidateOnAnimation() } }
    var shapeWidth: Float = 1f
        set(value) { if (field != value) { field = value; postInvalidateOnAnimation() } }
    var shapeLineStyle: ShapeLineStyle = ShapeLineStyle.Solid
        set(value) { if (field != value) { field = value; postInvalidateOnAnimation() } }
    var fillColor: Int = Color.BLACK
    var onColorPicked: (Int) -> Unit = {}
    var lassoKind: LassoKind = LassoKind.Smart
        set(value) { if (field != value) finishGesture(); field = value }
    /** While something is to be circled for a study tool: loops only mark what they hold ([CirclePicks]) and select nothing. */
    internal var picks: CirclePicks? = null
        set(value) { if (field !== value) { field = value; postInvalidateOnAnimation() } }
    var eraserMode: EraserMode = EraserMode.Stroke
        set(value) { if (field != value) finishGesture(); field = value }
    var eraserWidth: Float = 22f
        set(value) { if (field != value) finishGesture(); field = value.coerceIn(4f, 80f) }
    var eraseActiveLayerOnly = true
    var onEraseFinished: () -> Unit = {}
    val hasPendingEdits: Boolean get() = editBaseline != null || dragBaseline != null || objectsBaseline != null || blocksBaseline != null || groupBase != null || connect.pending
    var activeLayerId: String = "ink"
        set(value) { if (field != value) { finishGesture(); resetFrontInk(); field = value; contentChanged() } }
    var layers: List<InkLayer> = listOf(InkLayer(id = "ink", name = "Layer 1"))
        set(value) { if (field != value) { finishGesture(); resetFrontInk(); field = value; contentChanged() } }
    var template: String = "blank"
        set(value) { if (field != value) { field = value; endlessPage = com.allient.folio.InfinitePaper.fixedWidth(value); updateBaseZoom(); contentChanged() } }
    /** The page's colour ([NotebookPage.paperColor]). */
    var paperColor: String = ""
        set(value) { if (field != value) { field = value; contentChanged() } }
    /** Tables and notes to count as light surfaces when this view does not draw them (the zoom window). */
    var surfaceBlocks: List<InkBlock>? = null
    /** [color] as it is written when it starts at [at]: see [NotebookPage.inkAt]. */
    private fun inkAt(at: Offset, color: Int): Int = if (!PagePaper.dark(paperColor)) color else
        NotebookPage(strokes = strokes, layers = layers, texts = texts, images = images, blocks = surfaceBlocks ?: blocks, paperColor = paperColor)
            .inkAt(at.x, at.y, documentHeight.toFloat() / width.coerceAtLeast(1), color)
    // --- Tables and sticky notes (InkBlock). Ink inside a table moves and scales with it. ---
    private var blockContent: List<InkBlock> = emptyList()
    var blocks: List<InkBlock>
        get() = blockContent
        set(value) { if (blockContent != value) { finishGesture(); resetFrontInk(); blockContent = value; contentChanged() } }
    var selectedBlockId: String? = null
        set(value) { if (field != value) { field = value; postInvalidateOnAnimation() } }
    var onBlocksChanged: (List<InkBlock>, List<InkStroke>, List<InkText>, List<InkImage>) -> Unit = { _, _, _, _ -> }
    var onBlockSelectionChanged: (String?) -> Unit = {}
    /**
     * Scroll layout: a sticky note dragged past this page's top (-1) or bottom (1) edge and let go there moves to that
     * neighbour page. Reports the page content after the drag, the note and the ink, text and images resting on it.
     */
    var onBlockPastEdge: ((blocks: List<InkBlock>, strokes: List<InkStroke>, texts: List<InkText>, images: List<InkImage>,
                           blockId: String, direction: Int, strokeIds: Set<String>, objectIds: Set<String>) -> Unit)? = null
    /** -1 / 1 while a dragged sticky note's finger is past the page's top / bottom edge; drawn as a bar on that edge. */
    private var blockPastEdge = 0
    private val edgeCue = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(150, 40, 116, 99) }
    private var blocksBaseline: Pair<List<InkBlock>, List<InkStroke>>? = null
    private var blockObjectsBaseline: Pair<List<InkText>, List<InkImage>>? = null
    /** Selected table cells as [firstRow, firstColumn, lastRow, lastColumn]; drawn over the selected table. */
    var selectedCells: List<Int>? = null
        set(value) { if (field != value) { field = value; postInvalidateOnAnimation() } }
    /** A touch that selected a block without moving it, with the page-normalised point. */
    var onBlockTap: (String, Float, Float) -> Unit = { _, _, _ -> }
    /** A sticky note was folded or opened: the strokes, texts, images, blocks and layers of the page after it. Null where notes can't be. */
    var onNoteFolded: ((NotebookPage) -> Unit)? = null
    private val folds = NoteFolds(this)
    /** Plays the videos and moving pictures of the page where they stand. */
    internal val video = NoteVideo(this)
    private fun playable() = imageContent.filter { image -> image.plays && layers.any { it.id == image.layerId && it.visible } }
    private fun foldableNotes() = if (onNoteFolded == null) emptyList() else blockContent.filter { it.kind == InkBlock.Sticky && editable(it.layerId) }
    private fun foldNote(id: String) {
        val done = onNoteFolded ?: return
        finishGesture(); if (selectedBlockId != null) deselectObject()
        val page = NotebookPage(strokes = strokes, layers = layers, texts = texts, images = images, blocks = blockContent)
        done(StickyFold.toggled(page, id, NoteFolds.tall(documentHeight, resources.displayMetrics.density), sides = !boundless, bottom = !infiniteCanvas))
    }
    /** The handwritten note [stroke] was written on, grown to hold it; null when nothing changes. */
    private fun grownNote(stroke: InkStroke): InkBlock? {
        if (stroke.brush == "Highlighter" || stroke.brush == "Marker") return null
        val notes = blockContent.filter { it.kind == InkBlock.Sticky && editable(it.layerId) }.ifEmpty { return null }
        val ink = stroke.bounds; val x = (ink.left + ink.right) / 2f; val y = (ink.top + ink.bottom) / 2f
        val note = notes.lastOrNull { x in it.x..it.x + it.width && y in it.y..it.y + it.height }
        val shape = documentHeight.toFloat() / width.coerceAtLeast(1)
        fun grown(it: InkBlock) = StickyGrowth.grown(it, ink, shape, sides = !boundless, bottom = !infiniteCanvas)
        return if (note != null) grown(note) else notes.asReversed().firstNotNullOfOrNull(::grown)
    }
    private var blockTouch = Offset.Zero
    private var draggingBlock = false
    private var resizingBlock = false
    private var blockStrokeIds: Set<String> = emptySet()
    /** Text boxes and images resting on the dragged block (a sticky note's content) move with it. */
    private var blockObjectIds: Set<String> = emptySet()
    /** Block handle being dragged: 0–3 corners (TL, TR, BR, BL), 4–7 sides (L, R, T, B). */
    private var blockHandle = 2
    private fun blockBounds(block: InkBlock) = RectF(block.x * width, block.y * documentHeight, (block.x + block.width) * width, (block.y + block.height) * documentHeight)
    private fun startBlockDrag(block: InkBlock, resize: Boolean) {
        draggingBlock = true; resizingBlock = resize; blocksBaseline = blockContent to strokes
        blockStrokeIds = strokeIndex.near(strokes, block.x, block.y, block.x + block.width, block.y + block.height).filter { s ->
            editable(s.layerId) && s.bounds.let { b ->
                (b.left + b.right) / 2f in block.x..(block.x + block.width) && (b.top + b.bottom) / 2f in block.y..(block.y + block.height)
            }
        }.map { it.id }.toSet()
        blockObjectsBaseline = texts to images
        val area = blockBounds(block)
        blockObjectIds = (texts.filter { editable(it.layerId) && it.kind == "plain" && textBounds(it).let { b -> area.contains(b.centerX(), b.centerY()) } }.map { it.id } +
            images.filter { editable(it.layerId) && imageBounds(it).let { b -> area.contains(b.centerX(), b.centerY()) } }.map { it.id }).toSet()
    }
    private fun moveBlock(point: Offset) {
        val id = selectedBlockId ?: return
        val dx = point.x - lastPosition.x; val dy = point.y - lastPosition.y
        var scaleX = 1f; var scaleY = 1f; var shiftX = 0f; var shiftY = 0f; var originX = 0f; var originY = 0f
        blockContent = blockContent.map { b ->
            if (b.id != id || !editable(b.layerId)) b
            else if (resizingBlock) {
                var left = b.x; var top = b.y; var right = b.x + b.width; var bottom = b.y + b.height
                if (blockHandle in setOf(0, 3, 4)) left = (left + dx).coerceAtMost(right - .04f)
                if (blockHandle in setOf(1, 2, 5)) right = (right + dx).coerceAtLeast(left + .04f)
                if (blockHandle in setOf(0, 1, 6)) top = (top + dy).coerceAtMost(bottom - .03f)
                if (blockHandle in setOf(2, 3, 7)) bottom = (bottom + dy).coerceAtLeast(top + .03f)
                if (!boundless) { left = left.coerceAtLeast(0f); top = top.coerceAtLeast(0f); right = right.coerceAtMost(1f); if (!endlessPage) bottom = bottom.coerceAtMost(1f) }
                scaleX = (right - left) / b.width; scaleY = (bottom - top) / b.height; originX = b.x; originY = b.y
                shiftX = left - b.x; shiftY = top - b.y
                b.copy(x = left, y = top, width = right - left, height = bottom - top)
            } else {
                val nx = if (boundless) b.x + dx else (b.x + dx).coerceIn(0f, (1f - b.width).coerceAtLeast(0f))
                val ny = if (boundless) b.y + dy else if (endlessPage) (b.y + dy).coerceAtLeast(0f) else (b.y + dy).coerceIn(0f, (1f - b.height).coerceAtLeast(0f))
                shiftX = nx - b.x; shiftY = ny - b.y
                b.copy(x = nx, y = ny)
            }
        }
        if (blockStrokeIds.isNotEmpty() && (shiftX != 0f || shiftY != 0f || scaleX != 1f || scaleY != 1f)) {
            strokes = strokes.map { s ->
                if (s.id !in blockStrokeIds) s else s.copy(points = s.points.map { p ->
                    if (resizingBlock) p.copy(x = originX + shiftX + (p.x - originX) * scaleX, y = originY + shiftY + (p.y - originY) * scaleY) else p.copy(x = p.x + shiftX, y = p.y + shiftY)
                })
            }
        }
        if (blockObjectIds.isNotEmpty() && (shiftX != 0f || shiftY != 0f || scaleX != 1f || scaleY != 1f)) {
            fun mx(x: Float) = if (resizingBlock) originX + shiftX + (x - originX) * scaleX else x + shiftX
            fun my(y: Float) = if (resizingBlock) originY + shiftY + (y - originY) * scaleY else y + shiftY
            textContent = texts.map { if (it.id in blockObjectIds) it.copy(x = mx(it.x), y = my(it.y)) else it }
            imageContent = images.map { if (it.id in blockObjectIds) it.copy(x = mx(it.x), y = my(it.y)) else it }
        }
        // Pushing a sticky note against the page's top or bottom edge (the note stops there and the finger keeps going, to
        // within 4 % of the edge) arms a move to that neighbour page. Touches never arrive from outside the page's visible
        // part, so the finger cannot simply be dragged past the edge.
        val moved = blockContent.firstOrNull { it.id == id }
        val edge = if (onBlockPastEdge == null || resizingBlock || infiniteCanvas || moved?.kind != InkBlock.Sticky) 0
            else if (moved.y <= .001f && point.y < .04f) -1 else if (moved.y + moved.height >= .999f && point.y > .96f) 1 else 0
        if (edge != blockPastEdge) { blockPastEdge = edge; performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK); postInvalidateOnAnimation() }
        contentChanged()
    }
    private fun publishBlocks() {
        val previous = blocksBaseline
        val wasResizing = resizingBlock
        val previousObjects = blockObjectsBaseline
        val movedStrokes = blockStrokeIds; val movedObjects = blockObjectIds; val edge = blockPastEdge
        blocksBaseline = null; blockObjectsBaseline = null; draggingBlock = false; resizingBlock = false; blockStrokeIds = emptySet(); blockObjectIds = emptySet()
        blockPastEdge = 0
        val handOff = onBlockPastEdge
        val id = selectedBlockId
        if (previous != null && edge != 0 && handOff != null && id != null) {
            postInvalidateOnAnimation()
            handOff(blockContent, strokes, texts, images, id, edge, movedStrokes, movedObjects); return
        }
        if (previous != null && (previous.first != blockContent || previous.second != strokes || previousObjects?.first != texts || previousObjects.second != images))
            onBlocksChanged(blockContent, strokes, texts, images)
        else if (previous != null && !wasResizing) selectedBlockId?.let { onBlockTap(it, blockTouch.x, blockTouch.y) }
    }

    private var textContent: List<InkText> = emptyList()
    var texts: List<InkText>
        get() = textContent
        set(value) { if (textContent != value) { finishGesture(); resetFrontInk(); textContent = value; contentChanged() } }
    private var imageContent: List<InkImage> = emptyList()
    var images: List<InkImage>
        get() = imageContent
        set(value) {
            if (imageContent == value) return
            finishGesture(); resetFrontInk()
            imageContent = value; contentChanged()
            val paths = value.map { it.path }.distinct()
            if (paths != imagePaths) { imagePaths = paths; imageBitmaps = emptyMap(); loadImages() }
        }
    private fun loadImages() {
        cancelImageLoad?.invoke()
        // Images already decoded (for example by the page-turn preview) are used at once, so the page never flashes blank.
        val edge = NotebookImageStore.edgeFor(imagePaths.size)
        val ready = imagePaths.mapNotNull { path -> NotebookImageStore.get(path, context.filesDir, allowDecode = false, maxEdge = edge)?.let { path to it } }.toMap()
        if (imagePaths.isNotEmpty() && ready.size == imagePaths.size) { cancelImageLoad = null; imageBitmaps = ready; contentChanged(); return }
        cancelImageLoad = NotebookImageStore.preload(images, context.filesDir) { imageBitmaps = it; contentChanged() }
    }
    var fingerDrawing: Boolean = false
    /** A pen touched the page (see [FingerDrawing.penUsed]). */
    var onPenDown: (() -> Unit)? = null
    /** What the pen's buttons do (see [PenButtonSettings]): holds are applied to the stroke here, clicks go to [onPenButton]. */
    var penButtons = PenButtonSettings()
    /** The pen held still at the end of a stroke draws the line or shape neatly ([recognizeShape]). */
    var holdForShapes = false
    /** The pen held still where it lands, before it draws, erases until it lifts; the pen comes back for the next stroke (issue #45). */
    var holdErases = false
    /** How long "held still" is, for both gestures. */
    var holdMillis = HoldGestures.DEFAULT_MILLIS
    private val eraseHold = Runnable { eraseHeldTouch() }
    /** Highlighter marks that are nearly straight become straight lines with round ends when the pen lifts. */
    var straightHighlighter = false
    /** A back-and-forth stroke of a writing pen over ink erases it ([crossesOut]). */
    var scribbleErases = false
    /** A scribble erased something (after the change was reported). */
    var onScribbleErased: () -> Unit = {}
    /** The wavy lines under misspelled words: over the page, never part of it. */
    val spelling = SpellingMarks(this)
    /** Where [box], in parts of the page, is in the window. */
    fun onScreen(box: RectF): RectF {
        val at = IntArray(2).also(::getLocationInWindow)
        fun x(value: Float) = value * width * zoomValue + panX + at[0]
        fun y(value: Float) = value * documentHeight * zoomValue + panY + at[1]
        return RectF(x(box.left), y(box.top), x(box.right), y(box.bottom))
    }
    /** During playback of a recording, the strokes not written yet at that moment: drawn faded, never changed. */
    var unwritten: Set<String> = emptySet()
        set(value) { if (field != value) { field = value; invalidate() } }
    private val fadePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private var holdAnchor = Offset.Zero
    private val shapeHold = Runnable { snapHeldShape() }
    var onPenButton: ((PenClickAction) -> Unit)? = null
    private val penButtonTracker = PenButtonTracker()
    private fun penButtonsChanged(event: MotionEvent) { penButtonTracker.update(event, penButtons)?.let { onPenButton?.invoke(it) } }
    /** A pen button held for Pan moves the page with the pen (touching, or hovering with "Work while hovering"). */
    private var penPanning = false
    private var penPanLast = Offset.Zero
    /** "Work while hovering" with a button held for the eraser: the hovering pen erases through touch events made from it. */
    private var hoverErasing = false
    private var hoverStroke = false
    private fun penPanTo(x: Float, y: Float) {
        val dx = x - penPanLast.x; val dy = y - penPanLast.y
        penPanLast = Offset(x, y)
        panX += dx
        // In the scroll layout the page list moves, not the page inside its box.
        if (penState == null) panY += dy else onVerticalFingerScroll?.invoke(-dy)
        constrainPan(); onZoomChanged(zoomValue); postInvalidateOnAnimation()
    }
    private fun endPenPan() {
        if (!penPanning) return
        penPanning = false
        if (penState != null) onVerticalFingerScrollEnd?.invoke()
    }
    /** Feeds the hovering pen to the touch path as a stroke, so it erases exactly as the touching eraser does (one undo step). */
    private fun hoverStroke(event: MotionEvent, action: Int) {
        val touch = MotionEvent.obtain(event).apply { this.action = action }
        hoverStroke = true
        try { onTouchEvent(touch) } finally { hoverStroke = false; touch.recycle() }
    }
    private fun endHoverActions(event: MotionEvent) {
        if (hoverErasing) { hoverErasing = false; hoverStroke(event, MotionEvent.ACTION_UP) }
        endPenPan()
    }
    var onLongPressSelection: ((Boolean) -> Unit)? = null
    var pinchToZoomEnabled: Boolean = true
    var singleFingerVerticalSwipe: Boolean = false
    var twoFingerVerticalScroll: Boolean = false
    var onVerticalFingerScroll: ((Float) -> Unit)? = null
    /** The fingers that were scrolling the page list lifted (Scroll layout: releases a pull past the last page). */
    var onVerticalFingerScrollEnd: (() -> Unit)? = null
    var singlePageFingerSwipeEnabled: Boolean = false
    var onHorizontalFingerSwipe: ((Int) -> Unit)? = null
    /**
     * Live horizontal page drag in pixels (negative = toward the next page); `released` is true once when the finger lifts.
     * When set, it replaces the instant [onHorizontalFingerSwipe] page turn (one finger with finger drawing off, two fingers otherwise).
     */
    var onPageDrag: ((Float, Boolean) -> Unit)? = null
    private var pageDragging = false
    private var pageDragX = 0f
    private var multiAxis = 0 // 0 undecided, 1 horizontal, 2 vertical
    private var multiTravel = Offset.Zero
    private var pageDragStartRawX = 0f
    private var previousMultiRawX = 0f
    private var multiStartZoom = 1f
    private var multiStartPan = Offset.Zero
    /** Screen x of a pointer. The page view itself moves during a page drag, so local x can't measure the drag. */
    private fun rawX(event: MotionEvent, index: Int) = event.getX(index) + (event.rawX - event.getX(0))
    private fun endPageDrag(release: Boolean) {
        if (pageDragging) { pageDragging = false; onPageDrag?.invoke(if (release) pageDragX else 0f, true) }
        pageDragX = 0f
    }
    private var fingerSwipeStartY = 0f
    private var fingerSwipeLastY = 0f
    private var fingerSwipeActive = false
    private var horizontalSwipeStart = Offset.Zero
    private var horizontalSwipeTracking = false
    /**
     * Which ways a sideways finger swipe may turn the page, decided when the finger lands (issue #24): both while the whole
     * page width is on screen; zoomed in, only towards an edge that is already showing (left edge: back, right edge: forward),
     * so a swipe pans the page until its edge and the next swipe from there turns it.
     */
    private var swipeTurnsBack = true
    private var swipeTurnsForward = true
    private var horizontalSwipeConsumed = false
    /** A finger held still takes what is under it, or asks for the menu of the page ([HoldMenu.kt]). */
    internal val hold = PageHold(this)
    /** Called first, so the page that was held becomes the current one. */
    var onHeldHere: () -> Unit = {}
    internal var onHeldPaper: (HeldPlace) -> Unit = {}
    /** Ink taken by a hold: the next touch beside it lets it go, and the tool works as usual. */
    private var heldInk = false
    private val selectsInPlace get() = mode == CanvasMode.Lasso || mode == CanvasMode.MoveSelection || (mode == CanvasMode.Write && !brush.eraser) || mode == CanvasMode.Shape
    internal fun holdable(x: Float, y: Float) = (mode in FOLDING_MODES || mode == CanvasMode.Shape || mode == CanvasMode.Fill) && !studying && picks == null && !ruler.visible &&
        selectedStrokeIds.isEmpty() && selectedObjectId == null && selectedBlockId == null && group == null && !penProximity.near(android.os.SystemClock.uptimeMillis()) &&
        // Where a finger writes, one held to erase or erasing already has its own use.
        !(fingerDrawing && mode == CanvasMode.Write && (brush.eraser || holdErases)) && position(x, y).let(::onPaper)
    /** What a hold at ([x], [y]) does, or null for nothing. */
    internal fun heldAt(x: Float, y: Float): (() -> Unit)? {
        if (penProximity.near(android.os.SystemClock.uptimeMillis())) return null
        val point = position(x, y); val item = objectAt(point.x * width, point.y * documentHeight) { !isPaper(it) }
        val ink = if (item == null) inkUnder(point) else emptySet()
        // The infinite canvas puts a pin where bare paper is held.
        if (item == null && ink.isEmpty() && infiniteCanvas) return null
        return {
            onHeldHere()
            // The page that becomes the current one is told about the selection only once it is.
            postDelayed({
                when {
                    item is InkBlock -> { selectedBlockId = item.id; onBlockSelectionChanged(item.id) }
                    item is InkText -> { selectedObjectId = item.id; selectedObjectIsText = true; onObjectSelectionChanged(item.id, true) }
                    item is InkImage -> { selectedObjectId = item.id; selectedObjectIsText = false; onObjectSelectionChanged(item.id, false) }
                    ink.isNotEmpty() -> { heldInk = true; selectedStrokeIds = ink; onSelectionChanged(ink) }
                    else -> { val at = IntArray(2); getLocationInWindow(at); onHeldPaper(HeldPlace(point, Offset(at[0] + x, at[1] + y))) }
                }
                if ((item != null || ink.isNotEmpty()) && !selectsInPlace && mode != CanvasMode.Objects) onLongPressSelection?.invoke(item != null)
                postInvalidateOnAnimation()
            }, 80)
        }
    }
    /** A picture as large as the page is its paper (an imported page), not a thing on it. */
    private fun isPaper(item: Any) = item is InkImage && item.width >= .9f && item.height >= .85f
    private fun inkUnder(point: Offset): Set<String> {
        val reach = dp(18f) / zoomValue; val x = point.x * width; val y = point.y * documentHeight; val tall = documentHeight / width.coerceAtLeast(1).toFloat()
        val hit = strokeIndex.near(strokes, point.x, point.y, point.x, point.y, reach / width.coerceAtLeast(1) * maxOf(1f, 1f / tall) + strokeIndex.widest(strokes) / 600f).filter { editable(it.layerId) }
            .mapNotNull { stroke -> distanceTo(stroke, x, y).let { if (it <= reach + stroke.width * width / 1200f) stroke to it else null } }.minByOrNull { it.second }?.first ?: return emptySet()
        val line = writingStrokes(NotebookPage(strokes = strokeIndex.near(strokes, 0f, hit.bounds.top, 1f, hit.bounds.bottom, .06f).filter { editable(it.layerId) }))
        return if (line.any { it.id == hit.id }) InkWord.around(hit, line, tall) else setOf(hit.id)
    }
    private fun distanceTo(stroke: InkStroke, x: Float, y: Float): Float {
        val points = stroke.points; var best = points.firstOrNull()?.let { hypot(x - it.x * width, y - it.y * documentHeight) } ?: return Float.MAX_VALUE
        for (i in 1 until points.size) {
            if (stroke.engine == "shape-v1" && points[i].pressure == SolidPen.LIFT) continue
            val ax = points[i - 1].x * width; val ay = points[i - 1].y * documentHeight; val bx = points[i].x * width - ax; val by = points[i].y * documentHeight - ay
            val long = bx * bx + by * by; val t = if (long == 0f) 0f else (((x - ax) * bx + (y - ay) * by) / long).coerceIn(0f, 1f)
            best = minOf(best, hypot(x - ax - bx * t, y - ay - by * t))
        }
        return best
    }
    var selectedStrokeIds: Set<String> = emptySet()
        set(value) { if (field != value) { field = value; postInvalidateOnAnimation() } }
    var onSelectionChanged: (Set<String>) -> Unit = {}
    /** The ids of pieces a lasso cut out of older ink: they are not newly written. */
    var onStrokesCut: (List<String>) -> Unit = {}
    var onZoomChanged: (Float) -> Unit = {}
    var infiniteCanvas: Boolean = false
    /** An endless page ([InfinitePaper.fixedWidth]): an infinite canvas with a page's two sides and its top. */
    internal var endlessPage: Boolean = false
        private set
    /** Growing every way: nothing holds what is on it. */
    private val boundless: Boolean get() = infiniteCanvas && !endlessPage
    private fun keepX(x: Float) = if (boundless) x else x.coerceIn(0f, 1f)
    private fun keepY(y: Float) = if (boundless) y else if (endlessPage) y.coerceAtLeast(0f) else y.coerceIn(0f, 1f)
    private fun onPaper(p: Offset) = boundless || (p.x in 0f..1f && p.y >= 0f && (endlessPage || p.y <= 1f))
    var onAddPin: (Offset) -> Unit = {}
    /** When positive, a page is `width * documentAspect` tall instead of filling the view, so a second, differently sized view maps ink uniformly. */
    var documentAspect: Float = 0f
        set(value) { if (field == value) return; field = value; cachedPage = null; updateBaseZoom(); postInvalidateOnAnimation() }
    /**
     * Scroll layout: one zoom for the whole document (issue #13). The editor sizes this view to the zoomed page, so the
     * page never moves vertically inside it: a vertical pan or a pinch's vertical shift is collected in
     * [takeDocumentShift] and the editor scrolls the page list by it instead.
     */
    var documentZoom: Boolean = false
    private var documentShiftY = 0f
    /** The vertical movement (px, positive moves the content down) gathered since the last call. */
    fun takeDocumentShift(): Float = documentShiftY.also { documentShiftY = 0f }
    val documentPanX: Float get() = panX
    /** Applies the document's shared zoom and horizontal offset without reporting them back. */
    fun applyDocumentViewport(zoom: Float, x: Float) {
        val next = zoom.coerceIn(minZoom, 5f)
        if (next == zoomValue && x == panX && panY == 0f) return
        zoomValue = next; panX = x; panY = 0f
        val shift = documentShiftY; constrainPan(); documentShiftY = shift
        postInvalidateOnAnimation()
    }
    /**
     * Landscape: the page is shown as wide as it is in portrait ([pageWidthPx] screen pixels), centred, and scrolls
     * vertically, instead of stretching across the wider view. 0 = the page fills the view's width.
     */
    var pageWidthPx: Int = 0
        set(value) { if (field == value) return; field = value; updateBaseZoom(); postInvalidateOnAnimation() }
    /** The zoom of the default view: 1, or less when [pageWidthPx] keeps the page narrower than the view. */
    private var baseZoom = 1f
    private fun updateBaseZoom() {
        val next = if (pageWidthPx > 0 && !boundless && width > 0) (pageWidthPx.toFloat() / width).coerceIn(.05f, 1f) else 1f
        // Follow the new default only while the user is on the old one, so a zoom they chose is kept.
        if (kotlin.math.abs(zoomValue - baseZoom) < .001f) zoomValue = next
        baseZoom = next
        constrainPan(); onZoomChanged(zoomValue)
    }
    /** The tallest stroke Beautify still reads as a letter, in page units, at the size and zoom the page is written at. */
    val tallestLetter: Float get() = tallestLetter(documentHeight / resources.displayMetrics.density, zoomValue)
    /** The page's height over its width, as drawn. */
    val pageShape: Float get() = if (width > 0 && documentHeight > 0) documentHeight.toFloat() / width else 1.6f
    internal val documentHeight: Int get() = if (infiniteCanvas) (width * 1.6f).toInt().coerceAtLeast(1) else if (documentAspect > 0f) (width * documentAspect).toInt().coerceAtLeast(1) else height

    // --- Zoom window: a draggable box on the page whose contents are written in a magnified panel (see docs/ruler-and-zoom-window.md). ---
    /** Page-normalised box; its height tracks [zoomWindowRatio] (box height / width) so it matches the panel's shape. */
    var zoomWindow: RectF? = null
        set(value) { field = value; postInvalidateOnAnimation() }
    var zoomWindowRatio: Float = .5f
    var onZoomWindowChanged: (RectF) -> Unit = {}
    private var zoomWindowGesture = 0 // 0 none, 1 move, 2 resize
    private var zoomWindowGrab = Offset.Zero
    private val zoomWindowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xFF2A8CF0.toInt() }
    private val zoomWindowHandle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2A8CF0.toInt() }

    /** Show a page-normalised region filling this view's width (used by the zoom panel). */
    fun showRegion(region: RectF) {
        if (width <= 0 || region.width() <= 0f) return
        zoomValue = 1f / region.width()
        panX = width / 2f - region.centerX() * width * zoomValue
        panY = height / 2f - region.centerY() * documentHeight * zoomValue
        onZoomChanged(zoomValue); postInvalidateOnAnimation()
    }
    private fun clampZoomWindow(box: RectF): RectF {
        if (boundless) return box
        val w = box.width().coerceIn(.08f, 1f); val h = w * zoomWindowRatio
        val left = box.left.coerceIn(0f, (1f - w).coerceAtLeast(0f)); val top = if (endlessPage) box.top.coerceAtLeast(0f) else box.top.coerceIn(0f, (1f - h).coerceAtLeast(0f))
        return RectF(left, top, left + w, top + h)
    }
    private fun handleZoomWindowTouch(event: MotionEvent): Boolean {
        val point = position(event.x, event.y)
        val current = zoomWindow
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                finishGesture()
                val handleReach = dp(28f) / zoomValue
                if (current != null && hypot((point.x - current.right) * width, (point.y - current.bottom) * documentHeight) <= handleReach) zoomWindowGesture = 2
                else if (current != null && current.contains(point.x, point.y)) { zoomWindowGesture = 1; zoomWindowGrab = Offset(current.left - point.x, current.top - point.y) }
                else {
                    val w = (current?.width() ?: .4f).coerceIn(.08f, 1f)
                    zoomWindowGesture = 1; zoomWindowGrab = Offset(-w / 2f, -w * zoomWindowRatio / 2f)
                    val box = clampZoomWindow(RectF(point.x + zoomWindowGrab.x, point.y + zoomWindowGrab.y, point.x + zoomWindowGrab.x + w, point.y + zoomWindowGrab.y + w * zoomWindowRatio))
                    zoomWindow = box; onZoomWindowChanged(box)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val box = zoomWindow ?: return true
                val next = when (zoomWindowGesture) {
                    1 -> RectF(point.x + zoomWindowGrab.x, point.y + zoomWindowGrab.y, point.x + zoomWindowGrab.x + box.width(), point.y + zoomWindowGrab.y + box.height())
                    2 -> { val w = (point.x - box.left).coerceAtLeast(.08f); RectF(box.left, box.top, box.left + w, box.top + w * zoomWindowRatio) }
                    else -> null
                }
                if (next != null) clampZoomWindow(next).let { zoomWindow = it; onZoomWindowChanged(it) }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> zoomWindowGesture = 0
        }
        postInvalidateOnAnimation(); return true
    }
    private fun drawZoomWindow(canvas: Canvas, box: RectF) {
        val scale = 1f / zoomValue; val density = resources.displayMetrics.density
        zoomWindowPaint.strokeWidth = 2.2f * density * scale
        val l = box.left * width; val t = box.top * documentHeight; val r = box.right * width; val b = box.bottom * documentHeight
        zoomWindowPaint.style = Paint.Style.FILL; zoomWindowPaint.alpha = 22; canvas.drawRect(l, t, r, b, zoomWindowPaint)
        zoomWindowPaint.style = Paint.Style.STROKE; zoomWindowPaint.alpha = 255; canvas.drawRect(l, t, r, b, zoomWindowPaint)
        for (i in 0..2) for (j in 0..i) canvas.drawCircle(r - (2 + (2 - i) * 5) * density * scale, b - (2 + (2 - j) * 5) * density * scale, 1.4f * density * scale, zoomWindowHandle)
    }

    private var pinPending = false
    private var pinStart = Offset.Zero
    private val addPinRunnable = Runnable {
        if (pinPending && infiniteCanvas) {
            pinPending = false
            activePoints.clear(); ink.clearLive(); if (Build.VERSION.SDK_INT >= 29) frontInk?.cancelActive()
            activePointerId = MotionEvent.INVALID_POINTER_ID
            onAddPin(position(pinStart.x, pinStart.y)); postInvalidateOnAnimation()
        }
    }
    private fun foldTap(event: MotionEvent): Boolean = folds.touch(event, {
        if (mode !in FOLDING_MODES || picks != null || selectedStrokeIds.isNotEmpty() || selectedObjectId != null || group != null || penErasing(event)) null
        else position(event.x, event.y).let { folds.at(it.x, it.y, foldableNotes().filter { note -> note.id != selectedBlockId }, width, documentHeight, zoomValue) }
    }, ::foldNote)
    private fun videoTap(event: MotionEvent): Boolean = video.touch(event, {
        if (mode !in FOLDING_MODES || picks != null || selectedStrokeIds.isNotEmpty() || selectedObjectId != null || group != null || penErasing(event)) null
        else position(event.x, event.y).let { video.at(it.x, it.y, playable(), width, documentHeight, zoomValue) }
    }) { id -> imageContent.firstOrNull { it.id == id }?.let { finishGesture(); video.play(it, width, documentHeight, zoomValue, panY + it.y * documentHeight * zoomValue) } }
    private fun penErasing(event: MotionEvent) = (mode == CanvasMode.Write && brush.eraser) || event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER
    private fun blankAt(point: Offset): Boolean {
        val radius = dp(18f) / width.coerceAtLeast(1) / zoomValue
        // The eraser's reach below (radius, the widest stroke, a pixel), as a fraction of the page's height on the shorter side too.
        val reach = (radius + strokeIndex.widest(strokes) * 1.3f / 600f + 1f / width.coerceAtLeast(1)) * maxOf(1f, width / documentHeight.coerceAtLeast(1).toFloat())
        val hitInk = strokeIndex.near(strokes, point.x, point.y, point.x, point.y, reach).any { stroke ->
            InkGeometry.erase(listOf(stroke), point, point, radius * width, width.toFloat(), documentHeight.toFloat(), true) { true }.isEmpty() }
        return !hitInk && texts.none { point.x in it.x..(it.x + it.boxWidth) && point.y in it.y..(it.y + .12f) } &&
            images.none { point.x in it.x..(it.x + it.width) && point.y in it.y..(it.y + it.height) }
    }
    var onObjectsChanged: (List<InkText>, List<InkImage>) -> Unit = { _, _ -> }
    var onObjectSelectionChanged: (String?, Boolean) -> Unit = { _, _ -> }
    private fun applyBlockAction(block: InkBlock, action: CanvasAction) {
        if (action == CanvasAction.Fold) { foldNote(block.id); return }
        if (action != CanvasAction.Delete) { onCanvasAction(action); return }
        if (!editable(block.layerId)) return
        blockContent = blockContent.filterNot { it.id == block.id }
        contentChanged(); onBlocksChanged(blockContent, strokes, texts, images); deselectObject()
    }
    /** Selects an object from outside, e.g. a sticker just placed, without changing the tool. */
    fun selectObject(id: String, isText: Boolean) {
        selectedStrokeIds = emptySet(); onSelectionChanged(emptySet())
        selectedBlockId = null; onBlockSelectionChanged(null)
        selectedObjectId = id; selectedObjectIsText = isText; onObjectSelectionChanged(id, isText); invalidate()
    }
    fun selectBlock(id: String) {
        selectedStrokeIds = emptySet(); onSelectionChanged(emptySet())
        selectedObjectId = null; onObjectSelectionChanged(null, false)
        selectedBlockId = id; onBlockSelectionChanged(id); invalidate()
    }
    /** Whether a touch lands on the selected object, its frame, handles or bar, so it is grabbed instead of drawn over. */
    /** Where [action] stands in the bar of the selected ink, on the page. */
    @androidx.annotation.VisibleForTesting internal fun inkAction(action: CanvasAction): Offset? = selectionBounds()?.let { selectionActionRects(it, strokeActions.size, strokeBarGap).getOrNull(strokeActions.indexOf(action)) }
        ?.let { Offset(it.centerX() / width, it.centerY() / documentHeight) }
    private var fingerOnSelection = false
    private fun onSelected(x: Float, y: Float): Boolean {
        if (!selectsInPlace && mode != CanvasMode.Objects) return false
        if ((selectedObjectId != null || selectedBlockId != null) && hitsSelectedObject(x, y)) return true
        val box = if (selectedStrokeIds.isEmpty()) null else selectionBounds(); if (box == null) return false
        val reach = dp(20f) / zoomValue
        return RectF(box).apply { inset(-reach, -reach) }.contains(x, y) || rotateKnob(box).let { hypot(x - it.x, y - it.y) <= reach } || selectionActionRects(box, strokeActions.size, strokeBarGap).any { it.contains(x, y) }
    }
    private fun hitsSelectedObject(x: Float, y: Float): Boolean {
        val d = resources.displayMetrics.density / zoomValue
        blockContent.firstOrNull { it.id == selectedBlockId }?.let { block ->
            val b = blockBounds(block)
            return RectF(b).apply { inset(-24f * d, -24f * d) }.contains(x, y) || selectionActionRects(b, blockActions(block).size).any { it.contains(x, y) }
        }
        val box = selectedObjectBounds() ?: return false
        val xf = selectedObjectTransform() ?: return RectF(box).apply { inset(-24f * d, -24f * d) }.contains(x, y)
        if (selectionActionRects(objectPageBounds(box, xf), objectActions().size).any { it.contains(x, y) }) return true
        val local = toObjectFrame(x, y, xf.px, xf.py, xf.rotation, selectedObjectIsText && xf.flipX, selectedObjectIsText && xf.flipY)
        val reach = RectF(box).apply { inset(-24f * d, -24f * d); top -= ROTATE_HANDLE_DP * d }
        return reach.contains(local.x, local.y)
    }
    /** Lasso over objects: the topmost text, image or note whose centre is inside, or under a tap. */
    private fun selectObjectIn(polygon: List<Offset>, tap: Offset?): Boolean {
        fun inside(b: RectF): Boolean = if (tap != null) b.contains(tap.x * width, tap.y * documentHeight)
            else InkGeometry.contains(Offset(b.centerX() / width, b.centerY() / documentHeight), polygon)
        for (layer in layers.asReversed().filter { it.visible && !it.locked }) {
            when (val hit = frontToBack(layer.id).firstOrNull { item ->
                when (item) { is InkText -> inside(textBounds(item)); is InkImage -> inside(imageBounds(item)); is InkBlock -> inside(blockBounds(item)); else -> false }
            }) {
                is InkText -> { selectObject(hit.id, true); return true }
                is InkImage -> { selectObject(hit.id, false); return true }
                is InkBlock -> { selectBlock(hit.id); return true }
            }
        }
        return false
    }
    // ---- Group selection: a lasso that takes several texts, images, notes and ink at once ----
    private var group: GroupMembers? by mutableStateOf(null)
    private var groupBase: GroupContent? = null
    /** The arrows that hold the group's shapes without being in it: they follow, as when one shape moves. */
    private var groupLinks: ShapeLinks? = null
    /** 0 none, 1 moving, 2 scaling from a corner, 3 turning from the knob, 4 pressing the action bar. */
    private var groupGesture = 0
    private var groupStart = Offset.Zero
    private var groupPivot = Offset.Zero
    private var groupStartAngle = 0f
    private var groupStartBounds = RectF()
    var onGroupChanged: (List<InkStroke>, List<InkText>, List<InkImage>, List<InkBlock>) -> Unit = { _, _, _, _ -> }
    /** Copy or Cut from the group's action bar: the editor owns the clipboard (Delete is done here). */
    var onGroupAction: (CanvasAction) -> Unit = {}
    private var groupActionIndex = -1
    private val groupActions = listOf(CanvasAction.Copy, CanvasAction.Cut, CanvasAction.Delete)
    /** The members still on the page, on editable layers: what Copy and Cut take. */
    internal fun groupItems(): GroupContent? = group?.let { m ->
        GroupContent(strokes.filter { it.id in m.strokes && editable(it.layerId) }, textContent.filter { it.id in m.texts && editable(it.layerId) },
            imageContent.filter { it.id in m.images && editable(it.layerId) }, blockContent.filter { it.id in m.blocks && editable(it.layerId) })
    }
    internal fun groupActionRects(): List<RectF>? = groupBoundsPx?.let { selectionActionRects(it, groupActions.size) }
    /** Selects [members] as a group, after the editor has put them on the page (a paste). */
    fun selectGroupIds(members: GroupMembers) { if (members.count > 0) selectGroup(members) }
    val hasGroupSelection: Boolean get() = group != null
    fun clearGroup() { if (group != null) { group = null; postInvalidateOnAnimation() } }
    internal val groupBoundsPx: RectF? get() = group?.let { groupBounds(it) }
    private fun groupContent() = GroupContent(strokes, textContent, imageContent, blockContent)
    private fun textPageBounds(text: InkText): RectF =
        if (text.kind == "plain") GroupSelection.turnedBounds(textBounds(text), text.x * width, text.y * documentHeight, text.rotation, text.flipX, text.flipY) else textBounds(text)
    private fun imagePageBounds(image: InkImage): RectF =
        imageBounds(image).let { GroupSelection.turnedBounds(it, it.centerX(), it.centerY(), image.rotation, false, false) }
    /** Page boxes of everything in [members] that is still there and visible, one per item. */
    private fun groupBoxes(members: GroupMembers): List<RectF> {
        fun shown(id: String) = layers.any { it.id == id && it.visible }
        val boxes = mutableListOf<RectF>()
        strokes.filter { it.id in members.strokes && shown(it.layerId) && it.points.isNotEmpty() }.forEach { stroke ->
            boxes += RectF(stroke.points.minOf { it.x } * width - 8, stroke.points.minOf { it.y } * documentHeight - 8, stroke.points.maxOf { it.x } * width + 8, stroke.points.maxOf { it.y } * documentHeight + 8)
        }
        textContent.filter { it.id in members.texts && shown(it.layerId) }.forEach { boxes += textPageBounds(it) }
        imageContent.filter { it.id in members.images && shown(it.layerId) }.forEach { boxes += imagePageBounds(it) }
        blockContent.filter { it.id in members.blocks && shown(it.layerId) }.forEach { boxes += blockBounds(it) }
        return boxes
    }
    private fun groupBounds(members: GroupMembers): RectF? {
        val boxes = groupBoxes(members)
        if (boxes.isEmpty()) return null
        return RectF(boxes.minOf { it.left }, boxes.minOf { it.top }, boxes.maxOf { it.right }, boxes.maxOf { it.bottom })
    }
    /** The items on editable layers whose middle the lasso encloses, as the single-object pick does for one. */
    private fun objectsInLasso(polygon: List<Offset>, besides: Boolean): GroupMembers {
        val loop = RectF(polygon.minOf { it.x } * width, polygon.minOf { it.y } * documentHeight, polygon.maxOf { it.x } * width, polygon.maxOf { it.y } * documentHeight)
        // With ink in the loop ([besides]), an item the whole loop was drawn on is not meant.
        fun inside(b: RectF) = InkGeometry.contains(Offset(b.centerX() / width, b.centerY() / documentHeight), polygon) && !(besides && b.contains(loop))
        return GroupMembers(
            texts = textContent.filter { editable(it.layerId) && inside(textPageBounds(it)) }.map { it.id }.toSet(),
            images = imageContent.filter { editable(it.layerId) && inside(imagePageBounds(it)) }.map { it.id }.toSet(),
            blocks = blockContent.filter { editable(it.layerId) && inside(blockBounds(it)) }.map { it.id }.toSet())
    }
    private fun selectGroup(members: GroupMembers) {
        selectedStrokeIds = emptySet(); onSelectionChanged(emptySet())
        deselectObject()
        group = members; postInvalidateOnAnimation()
    }
    private fun showGroup(content: GroupContent) { strokes = content.strokes; textContent = content.texts; imageContent = content.images; blockContent = content.blocks; contentChanged() }
    private fun groupMotion(point: Offset): GroupMotion {
        val px = point.x * width; val py = point.y * documentHeight
        return when (groupGesture) {
            2 -> GroupMotion(groupPivot.x, groupPivot.y, scale = (hypot(px - groupPivot.x, py - groupPivot.y) / hypot(groupStart.x - groupPivot.x, groupStart.y - groupPivot.y).coerceAtLeast(1f)).coerceIn(.1f, 20f))
            3 -> GroupMotion(groupPivot.x, groupPivot.y, radians = kotlin.math.atan2(py - groupPivot.y, px - groupPivot.x) - groupStartAngle)
            else -> {
                var dx = px - groupStart.x; var dy = py - groupStart.y
                if (!boundless) {
                    // The whole group stays on the page, whatever its shape.
                    val lowX = -groupStartBounds.left; val highX = width - groupStartBounds.right
                    val lowY = -groupStartBounds.top; val highY = documentHeight - groupStartBounds.bottom
                    dx = dx.coerceIn(minOf(lowX, highX), maxOf(lowX, highX)); dy = if (endlessPage) dy.coerceAtLeast(lowY) else dy.coerceIn(minOf(lowY, highY), maxOf(lowY, highY))
                }
                GroupMotion(0f, 0f, dx = dx, dy = dy)
            }
        }
    }
    /** Handles a touch while a group is selected; false lets the normal tools see it (a touch away from the group lets it go). */
    private fun groupTouch(event: MotionEvent, action: Int, index: Int): Boolean {
        val members = group ?: return false
        val point = position(event.getX(index), event.getY(index))
        val px = point.x * width; val py = point.y * documentHeight
        when (action) {
            MotionEvent.ACTION_DOWN -> {
                if (mode != CanvasMode.Lasso && mode != CanvasMode.MoveSelection) { group = null; return false }
                val bounds = groupBounds(members) ?: run { group = null; return false }
                finishGesture()
                val reach = dp(20f) / zoomValue
                val corners = listOf(Offset(bounds.left, bounds.top), Offset(bounds.right, bounds.top), Offset(bounds.right, bounds.bottom), Offset(bounds.left, bounds.bottom))
                val knob = Offset(bounds.centerX(), bounds.top - dp(ROTATE_HANDLE_DP) / zoomValue)
                groupStart = Offset(px, py); groupStartBounds = bounds
                groupGesture = when {
                    selectionActionRects(bounds, groupActions.size).indexOfFirst { it.contains(px, py) }.also { groupActionIndex = it } >= 0 -> 4
                    hypot(px - knob.x, py - knob.y) <= reach -> { groupPivot = Offset(bounds.centerX(), bounds.centerY()); groupStartAngle = kotlin.math.atan2(py - groupPivot.y, px - groupPivot.x); 3 }
                    corners.indices.any { hypot(px - corners[it].x, py - corners[it].y) <= reach } -> {
                        val grabbed = corners.indices.first { hypot(px - corners[it].x, py - corners[it].y) <= reach }
                        groupPivot = corners[(grabbed + 2) % 4]; 2
                    }
                    bounds.contains(px, py) -> 1
                    else -> { group = null; postInvalidateOnAnimation(); return false }
                }
                groupLinks = null
                if (groupGesture != 4) { groupBase = groupContent(); groupLinks = links(members.strokes, strokes, textContent).takeIf { !it.empty } }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (groupGesture == 0) return false
                val base = groupBase ?: return true
                if (groupGesture in 1..3) {
                    val moved = GroupSelection.apply(base, members, groupMotion(point), width.toFloat(), documentHeight.toFloat(), infiniteCanvas, endlessPage, ::editable)
                    showGroup(groupLinks?.follow(moved.strokes)?.let { (all, words) ->
                        moved.copy(strokes = all, texts = moved.texts.mapIndexed { i, text -> if (text.id in members.texts) text else words[i] })
                    } ?: moved)
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val gesture = groupGesture; val base = groupBase
                groupGesture = 0; groupBase = null; groupLinks = null
                if (gesture == 0) return false
                if (gesture == 4) {
                    val pressed = groupBounds(members)?.let { selectionActionRects(it, groupActions.size).indexOfFirst { rect -> rect.contains(px, py) } } ?: -1
                    if (action == MotionEvent.ACTION_UP && pressed >= 0 && pressed == groupActionIndex) { if (groupActions[pressed] == CanvasAction.Delete) runGroupAction(CanvasAction.Delete) else onGroupAction(groupActions[pressed]) }
                } else if (action == MotionEvent.ACTION_CANCEL) { if (base != null) showGroup(base) }
                else if (base != null && groupContent() != base) { onGroupChanged(strokes, textContent, imageContent, blockContent) }
                postInvalidateOnAnimation()
                return true
            }
        }
        return false
    }
    internal fun runGroupAction(action: CanvasAction) {
        val members = group ?: return
        if (action != CanvasAction.Delete) return
        strokes = strokes.filterNot { it.id in members.strokes && editable(it.layerId) }
        textContent = textContent.filterNot { it.id in members.texts && editable(it.layerId) }
        imageContent = imageContent.filterNot { it.id in members.images && editable(it.layerId) }
        blockContent = blockContent.filterNot { it.id in members.blocks && editable(it.layerId) }
        contentChanged(); group = null
        onGroupChanged(strokes, textContent, imageContent, blockContent)
    }
    private fun frontToBack(layerId: String) = PageOrder.objects(NotebookPage(texts = texts, images = images, blocks = blockContent), layerId).asReversed()
    fun deselectObject() { group = null; selectedObjectId = null; selectedBlockId = null; onBlockSelectionChanged(null); onObjectSelectionChanged(null, false); invalidate() }
    val zoom: Float get() = zoomValue
    /** Pages stop at 25 %, or where a low, wide view shows the whole page; the infinite canvas zooms out far enough to see a whole large map (issue #11). */
    private val minZoom: Float get() = if (boundless) MIN_INFINITE_ZOOM else minOf(.25f, baseZoom)
    private var pinchZoom: Float? = null
    /** Where the page is drawn: on whole pixels while it is drawn from a texture (not zoomed in), so its ink stays sharp (issue #33). */
    private fun drawnPan(pan: Float) = if (zoomValue <= 1.01f && pinchZoom == null) kotlin.math.round(pan) else pan
    val viewportCenterX: Float get() = if (width > 0) ((width / 2f - panX) / width / zoomValue).let { if (infiniteCanvas) it else it.coerceIn(0f, 1f) } else .5f
    val viewportCenterY: Float get() = if (documentHeight > 0) ((height / 2f - panY) / documentHeight / zoomValue).let { if (infiniteCanvas) it else it.coerceIn(0f, 1f) } else .5f
    /** The middle of the part of the page on the screen, in parts of the page: in the Scroll layout the view is as tall as the page, and its own middle can be off the screen. */
    fun shownCenter(): PointF {
        val shown = Rect()
        if (infiniteCanvas || width <= 0 || documentHeight <= 0 || !getLocalVisibleRect(shown)) return PointF(viewportCenterX, viewportCenterY)
        return PointF(((shown.exactCenterX() - panX) / width / zoomValue).coerceIn(0f, 1f), ((shown.exactCenterY() - panY) / documentHeight / zoomValue).coerceIn(0f, 1f))
    }
    val viewportSpanY: Float get() = height.toFloat() / documentHeight / zoomValue
    fun jumpTo(x: Float, y: Float, scale: Float = zoomValue) {
        finishGesture(); resetFrontInk(); zoomValue = scale.coerceIn(minOf(.1f, minZoom), 5f)
        panX = width / 2f - x * width * zoomValue; panY = height / 2f - y * documentHeight * zoomValue
        constrainPan(); onZoomChanged(zoomValue); invalidate()
    }
    /** Moves the page so [box] (parts of the page) is on the screen, when it is not. */
    fun bringIntoView(box: RectF) {
        val left = panX + box.left * width * zoomValue; val right = panX + box.right * width * zoomValue
        val top = panY + box.top * documentHeight * zoomValue; val bottom = panY + box.bottom * documentHeight * zoomValue
        if (left < 0f || top < 0f || right > width || bottom > height) jumpTo(box.centerX(), box.centerY())
    }
    fun locateContent() {
        val points = strokes.flatMap { it.points }
        val xs = points.map { it.x } + texts.map { it.x } + images.map { it.x }
        val ys = points.map { it.y } + texts.map { it.y } + images.map { it.y }
        if (xs.isEmpty()) { resetViewport(); return }
        val left = xs.min(); val right = xs.max(); val top = ys.min(); val bottom = ys.max()
        val scale = minOf(.85f / (right-left).coerceAtLeast(.5f), height * .85f / ((bottom-top).coerceAtLeast(.5f) * documentHeight)).coerceIn(minOf(.1f, minZoom), 2f)
        jumpTo((left+right)/2, (top+bottom)/2, scale)
    }

    fun flushInput() { finishGesture() }
    /** A stroke is being drawn right now. */
    val writing: Boolean get() = activePoints.isNotEmpty()

    fun setZoom(value: Float) {
        finishGesture(); resetFrontInk()
        val old = zoomValue
        zoomValue = value.coerceIn(minZoom, 5f)
        val factor = zoomValue / old
        panX = width / 2f - (width / 2f - panX) * factor
        panY = height / 2f - (height / 2f - panY) * factor
        constrainPan(); onZoomChanged(zoomValue); postInvalidateOnAnimation()
    }
    fun resetViewport() { finishGesture(); resetFrontInk(); zoomValue = baseZoom; panX = 0f; panY = 0f; constrainPan(); onZoomChanged(zoomValue); postInvalidateOnAnimation() }
    fun panToFraction(x: Float, y: Float) {
        if (infiniteCanvas) { jumpTo(x, y); return }
        panX = (width * (1f - zoomValue) / 2f) - (x.coerceIn(0f, 1f) - .5f) * width * zoomValue
        panY = height / 2f - y.coerceIn(0f, 1f) * documentHeight * zoomValue
        constrainPan(); onZoomChanged(zoomValue); postInvalidateOnAnimation()
    }
    private fun constrainPan() {
        if (boundless) return
        if (endlessPage) {
            // Centred while it is narrower than the view, else kept between its sides; it starts at the top and has no end.
            val pageW = width * zoomValue
            panX = if (pageW <= width) (width - pageW) / 2f else panX.coerceIn(width - pageW, 0f)
            panY = panY.coerceAtMost(0f)
            return
        }
        if (documentZoom) {
            val pageW = width * zoomValue
            panX = if (pageW <= width) (width - pageW) / 2f else panX.coerceIn(width - pageW, 0f)
            documentShiftY += panY; panY = 0f
            return
        }
        // Each axis: centred while the page fits, otherwise kept inside the page. In a split-screen window the page keeps
        // its full-screen shape (documentAspect), so it can be taller than the view and scrolls at 100%.
        val pageW = width * zoomValue; val pageH = documentHeight * zoomValue
        panX = if (pageW <= width) (width - pageW) / 2f else panX.coerceIn(width - pageW, 0f)
        panY = if (snug) 0f else if (pageH <= height) (height - pageH) / 2f else panY.coerceIn(height - pageH, 0f)
    }
    /**
     * The page is as wide as the view and almost as tall: a page keeps its shape for good, and bars that became lower leave
     * a little room. It stands at the top and the rest is painted as its paper, instead of a grey band above and below.
     */
    private val snug: Boolean get() = !infiniteCanvas && !documentZoom && zoomValue > .999f && height - documentHeight * zoomValue in 0f..height * SNUG_ROOM
    /** The page is taller than the view (split screen) and can be scrolled at its current zoom. */
    private val pageScrolls: Boolean get() = !infiniteCanvas && documentHeight * zoomValue > height + 1f
    /** Page height / width, for views (zoom window) that must map ink the same way. */
    val pageAspect: Float get() = documentHeight.toFloat() / width.coerceAtLeast(1)
    internal fun editable(id: String) = layers.any { it.id == id && it.visible && !it.locked }
    /** Where a point of the page is in this view. */
    internal fun inView(x: Float, y: Float) = Offset(panX + x * width * zoomValue, panY + y * documentHeight * zoomValue)
    private fun position(x: Float, y: Float) = Offset((x - panX) / zoomValue / width.coerceAtLeast(1), (y - panY) / zoomValue / documentHeight.coerceAtLeast(1))
    private fun gesturePosition(x: Float, y: Float): Offset {
        if (gestureMode == CanvasMode.Pan) return Offset(x, y)
        if (rulerSnapSide != 0 && edgeRuler.visible) { val snapped = edgeRuler.projectToEdge(x + rulerShift.x, y + rulerShift.y, rulerSnapSide); return position(snapped.x - rulerShift.x, snapped.y - rulerShift.y) }
        return position(x, y)
    }

    // --- Ruler: screen-space straightedge. Fingers move/rotate it; the pen snaps to its edge. ---
    internal val ruler = Ruler()
    private var rulerSnapSide = 0
    private val rulerTouch = RulerTouch(ruler)
    /** The Scroll layout's one ruler, fixed on the screen above all its pages; it is drawn and dragged by [documentRuler], and here only guides the pen. */
    internal var documentRuler: DocumentRulerState? = null
    private val edgeRuler get() = documentRuler?.ruler ?: ruler
    /** From this view's coordinates to those of [edgeRuler], read when a stroke starts. */
    private var rulerShift = Offset.Zero
    var rulerVisible: Boolean
        get() = ruler.visible
        set(value) {
            if (ruler.visible == value) return
            ruler.visible = value
            if (!value) { rulerTouch.end(); rulerSnapSide = 0 }
            postInvalidateOnAnimation()
        }
    private fun rulerTolerance() = dp(22f)
    private fun engageRuler(x: Float, y: Float) {
        rulerSnapSide = 0
        val ruler = edgeRuler
        if (!ruler.visible || !(gestureMode == CanvasMode.Shape || (gestureMode == CanvasMode.Write && !activeBrush.eraser))) return
        rulerShift = documentRuler?.let { shared -> IntArray(2).let { at -> getLocationInWindow(at); Offset(at[0] - shared.origin.x, at[1] - shared.origin.y) } } ?: Offset.Zero
        val a = ruler.across(x + rulerShift.x, y + rulerShift.y); val half = ruler.thickness / 2f
        val toTop = abs(a - half); val toBottom = abs(a + half)
        if (minOf(toTop, toBottom) <= dp(24f)) rulerSnapSide = if (toTop <= toBottom) 1 else -1
    }
    private fun handleRulerTouch(event: MotionEvent): Boolean {
        val taken = when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> rulerTouch.down(event.x, event.y, isStylus(event.getToolType(0)), width, height, rulerTolerance())
            MotionEvent.ACTION_POINTER_DOWN -> rulerTouch.active.also { if (event.pointerCount == 2) rulerTouch.second(event.getX(0), event.getY(0), event.getX(1), event.getY(1)) }
            MotionEvent.ACTION_MOVE -> rulerTouch.active.also {
                if (event.pointerCount >= 2) rulerTouch.moved(event.getX(0), event.getY(0), event.getX(1), event.getY(1)) else rulerTouch.moved(event.x, event.y)
            }
            MotionEvent.ACTION_POINTER_UP -> rulerTouch.active.also { val left = if (event.actionIndex == 0) 1 else 0; rulerTouch.liftedOne(event.getX(left), event.getY(left)) }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> rulerTouch.active.also { rulerTouch.end() }
            else -> rulerTouch.active
        }
        if (taken) postInvalidateOnAnimation()
        return taken
    }

    private fun resetFrontInk() { if (Build.VERSION.SDK_INT >= 29) frontInk?.reset() }
    private fun canUseFrontInk() = Build.VERSION.SDK_INT >= 29 && isHardwareAccelerated && frontInk != null &&
        // A highlighter is mixed with the page, which ink on a surface of its own cannot be.
        activeBrush.name != HighlightGround.HIGHLIGHTER && !NaturalMediaRenderer.supports(activeBrush.name) && !ink.drawsLiveInPasses(activeBrush) &&
        mode == CanvasMode.Write && !activeBrush.eraser && editable(activeLayerId) &&
        layers.lastOrNull { it.visible }?.id == activeLayerId && texts.none { it.layerId == activeLayerId }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow(); loadImages(); viewTreeObserver.addOnPreDrawListener(watchPictures)
        // Not on Mali GPUs before Android 14: the layer's surface made libhwui abort (LowLatencyInk).
        if (Build.VERSION.SDK_INT >= 29 && isHardwareAccelerated && LowLatencyInk.safe(context)) {
            frontInk = FrontBufferedInkController(this, ink, {
                cachedPage = null
                contentRevision++
                // Ink removes its wet copy in this UI loop. Schedule the dry page
                // for the same traversal, without postInvalidateOnAnimation's delay.
                invalidate()
            }).also { it.attach() }
        }
    }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (oldw != 0 && oldh != 0 && (w != oldw || h != oldh)) { finishGesture(); resetFrontInk() }
        super.onSizeChanged(w, h, oldw, oldh)
        updateBaseZoom()
    }
    // All input belongs to our pressure filter; the authoring child only renders accepted samples.
    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (video.takes(event)) return false
        val pointerType = if (event.pointerCount > 0) event.getToolType(0) else MotionEvent.TOOL_TYPE_UNKNOWN
        val pointerIsStylus = isStylus(pointerType)
        val pointerIsMouse = pointerType == MotionEvent.TOOL_TYPE_MOUSE
        // In the stacked-page layout, let a finger gesture reach the parent
        // vertical scroller; stylus and mouse input remain captured by this page canvas.
        if (singleFingerVerticalSwipe && mode != CanvasMode.FreeZoom && event.pointerCount == 1 && !pointerIsStylus && !pointerIsMouse) return false
        return true
    }
    override fun onDetachedFromWindow() {
        penState?.let { it.fingers -= this; if (it.contact === this) it.contact = null }
        removeCallbacks(addPinRunnable)
        penPanning = false; hoverErasing = false
        endPageDrag(false)
        finishGesture()
        if (Build.VERSION.SDK_INT >= 29) frontInk?.detach()
        frontInk = null
        video.stop(); hold.stop()
        cancelImageLoad?.invoke(); cancelImageLoad = null
        viewTreeObserver.removeOnPreDrawListener(watchPictures); sharp.release()
        strokeIndex.clear(); dragPlan = null
        if (Build.VERSION.SDK_INT >= 29) pageCommands?.release()
        pageCommands = null
        ink.release(); imageBitmaps = emptyMap()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!backendReported) {
            android.util.Log.i("FolioInk", "Jetpack Ink 1.1.0-alpha09; hardwareCanvas=${canvas.isHardwareAccelerated}; commandCache=${Build.VERSION.SDK_INT >= 29 && canvas.isHardwareAccelerated}")
            backendReported = true
        }
        canvas.save()
        // Keep the viewport in screen coordinates. Clipping after translate/scale
        // expands the clip with the page, so panned content can paint into the rails.
        canvas.clipRect(0, 0, width, height)
        if (infiniteCanvas) canvas.drawColor(if (endlessPage && width * zoomValue < width - 1f) PAGE_DESK_COLOR else com.allient.folio.InfinitePaper.parse(template)?.background ?: Color.WHITE)
        // A page smaller than the view (landscape, zoomed out) sits on a grey desk so its edges show.
        if (!infiniteCanvas && (width * zoomValue < width - 1f || documentHeight * zoomValue < height - 1f)) canvas.drawColor(if (snug) PagePaper.argb(paperColor) else PAGE_DESK_COLOR)
        canvas.translate(drawnPan(panX), drawnPan(panY)); canvas.scale(zoomValue, zoomValue)
        if (infiniteCanvas) {
            val top = -panY / zoomValue; val bottom = (height - panY) / zoomValue
            // An endless page has its paper between its two sides only.
            if (endlessPage) { canvas.save(); canvas.clipRect(0f, top, width.toFloat(), bottom) }
            NotebookRenderer.drawInfinitePattern(canvas, template, width.toFloat(), -panX / zoomValue, top, (width - panX) / zoomValue, bottom, zoomValue)
            if (endlessPage) canvas.restore()
        }
        // The drag is over: what it moved goes back to its place on the page.
        if (!lifting && lift.active) { cachedPage = null; contentRevision++ }
        if (!lifting) lift.clear()
        val page = cachedPage ?: NotebookPage(id = "render-cache", strokes = lift.without(if (Build.VERSION.SDK_INT >= 29) strokes.filterNot { frontInk?.isPending(it.id) == true } else strokes, false) { it.id }, template = template,
            layers = layers, texts = lift.without(texts, true) { it.id }, images = images, blocks = blocks, paperColor = paperColor).also { cachedPage = it }
        // With the pictures there are now: one still being read counts as light.
        val ground = HighlightGround(page) { PictureTone.dark(imageBitmaps[it.path]) }
        fun drawLive(target: Canvas) {
            if (editable(activeLayerId)) {
                if (activePoints.isNotEmpty() && (Build.VERSION.SDK_INT < 29 || frontInk?.hasActive != true)) {
                    val blend = if (activeBrush.name == HighlightGround.HIGHLIGHTER && ground.multipliesAt(activePoints[0].x, activePoints[0].y)) NotebookRenderer.multiply else null
                    if (blend != null) target.saveLayer(null, blend)
                    ink.drawLive(target, width, documentHeight, zoomValue)
                    if (blend != null) target.restore()
                }
                shapeEnd?.let { connect.drawTargetAt(target, shapeKind, Offset(it.x * width, it.y * documentHeight)) }
                shapeStroke()?.let { NotebookRenderer.drawStroke(target, it, width.toFloat(), documentHeight.toFloat()) }
            }
        }
        if (Build.VERSION.SDK_INT >= 29 && canvas.isHardwareAccelerated) {
            val commands = pageCommands ?: CompletedInkPageCache().also { pageCommands = it }
            // What the screen shows, in page pixels; not given during a pinch, which only scales the picture it started from.
            val visible = if (pinchZoom != null) null else RectF(-panX / zoomValue, -panY / zoomValue, (width - panX) / zoomValue, (height - panY) / zoomValue)
            commands.draw(canvas, page, contentRevision, width, documentHeight, pinchZoom ?: zoomValue, imageBitmaps, context.filesDir, ink, activeLayerId, ::drawLive, infiniteCanvas, visible, sharp.parts, ground)
        } else {
            // Software/API 25–28 fallback preserves the same layer order and vector data.
            val index = layers.indexOfFirst { it.id == activeLayerId }.coerceAtLeast(0)
            // The active layer's objects above the ink (z >= PageOrder.INK) are drawn after the live stroke.
            fun over(layerId: String, z: Float) = layerId == activeLayerId && z >= PageOrder.INK
            NotebookRenderer.drawPage(canvas, page.copy(layers = layers.take(index + 1), texts = page.texts.filterNot { over(it.layerId, it.z) },
                images = images.filterNot { over(it.layerId, it.z) }, blocks = blocks.filterNot { over(it.layerId, it.z) }),
                width, documentHeight, context.filesDir, allowImageDecode = false, ink = ink, viewportZoom = zoomValue, imageBitmaps = imageBitmaps, covers = false, sharp = sharp.parts, ground = ground)
            drawLive(canvas)
            NotebookRenderer.drawPage(canvas, page.copy(layers = layers.drop(index), strokes = page.strokes.filter { it.layerId != activeLayerId },
                texts = page.texts.filter { it.layerId != activeLayerId || it.z >= PageOrder.INK }, images = images.filter { it.layerId != activeLayerId || it.z >= PageOrder.INK },
                blocks = blocks.filter { it.layerId != activeLayerId || it.z >= PageOrder.INK }),
                width, documentHeight, context.filesDir, allowImageDecode = false, ink = ink, viewportZoom = zoomValue, imageBitmaps = imageBitmaps, drawBackground = false, covers = false, sharp = sharp.parts, ground = ground)
        }
        lift.draw(canvas, strokes, texts, layers, width, documentHeight, context.filesDir, ink, zoomValue, ground)
        NotebookRenderer.drawCovers(canvas, NotebookPage(blocks = blockContent, layers = layers), width.toFloat(), documentHeight.toFloat(), studying, revealedCovers, currentCover)
        val coverFrom = coverStart; val coverTo = coverEnd
        if (mode == CanvasMode.Cover && coverFrom != null && coverTo != null) canvas.drawRect(
            minOf(coverFrom.x, coverTo.x) * width, minOf(coverFrom.y, coverTo.y) * documentHeight,
            maxOf(coverFrom.x, coverTo.x) * width, maxOf(coverFrom.y, coverTo.y) * documentHeight, freeZoomPaint)
        if (dragBaseline != null && (snapGuidesX.isNotEmpty() || snapGuidesY.isNotEmpty())) {
            val guide = freeZoomPaint
            snapGuidesX.forEach { canvas.drawLine(it, 0f, it, documentHeight.toFloat(), guide) }
            snapGuidesY.forEach { canvas.drawLine(0f, it, width.toFloat(), it, guide) }
        }
        if (unwritten.isNotEmpty()) fadeUnwritten(canvas)
        video.follow(playable(), panX, panY, width, documentHeight, zoomValue)
        video.draw(canvas, playable(), width, documentHeight, zoomValue)
        if (!studying) folds.draw(canvas, foldableNotes().filter { it.id != selectedBlockId }, width, documentHeight, zoomValue)
        spelling.draw(canvas, width, documentHeight, zoomValue)
        selectionBounds()?.let { drawTransformBox(canvas, it) }
        blockContent.firstOrNull { it.id == selectedBlockId }?.let { block ->
            val bounds = blockBounds(block)
            // Notes and tables use the same frame and bar as other objects (no rotation).
            drawTransformFrame(canvas, bounds, sides = true, rotate = false)
            val actions = blockActions(block)
            drawActionBar(canvas, selectionActionRects(bounds, actions.size), actions)
            val cells = selectedCells
            if (block.kind == InkBlock.Table && cells != null && cells.size == 4) {
                val rows = block.rows.ifEmpty { listOf(1f) }; val columns = block.columns.ifEmpty { listOf(1f) }
                val rowSum = rows.sum().coerceAtLeast(.001f); val columnSum = columns.sum().coerceAtLeast(.001f)
                val r0 = cells[0].coerceIn(0, rows.lastIndex); val r1 = cells[2].coerceIn(r0, rows.lastIndex)
                val c0 = cells[1].coerceIn(0, columns.lastIndex); val c1 = cells[3].coerceIn(c0, columns.lastIndex)
                val top = bounds.top + bounds.height() * rows.take(r0).sum() / rowSum; val bottom = bounds.top + bounds.height() * rows.take(r1 + 1).sum() / rowSum
                val left = bounds.left + bounds.width() * columns.take(c0).sum() / columnSum; val right = bounds.left + bounds.width() * columns.take(c1 + 1).sum() / columnSum
                val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x442A8CF0 }
                canvas.drawRect(left, top, right, bottom, fill); canvas.drawRect(left, top, right, bottom, selectionPaint)
            }
        }
        selectedObjectBounds()?.let {
            val xform = selectedObjectTransform()
            if (xform != null) {
                // Same frame as ink selections, turned with the object; the action bar stays upright.
                canvas.save(); canvas.rotate(xform.rotation, xform.px, xform.py)
                if (selectedObjectIsText) canvas.scale(if (xform.flipX) -1f else 1f, if (xform.flipY) -1f else 1f, xform.px, xform.py)
                drawTransformFrame(canvas, it, sides = !selectedObjectIsText)
                canvas.restore()
                val actions = objectActions(); drawActionBar(canvas, selectionActionRects(objectPageBounds(it, xform), actions.size), actions)
            } else {
                canvas.drawRect(it, selectionPaint)
                canvas.drawCircle(it.right, it.bottom, 7f / zoomValue, handlePaint)
            }
        }
        group?.let { members ->
            val bounds = groupBounds(members)
            if (bounds == null) group = null
            else if (mode == CanvasMode.Lasso || mode == CanvasMode.MoveSelection) {
                groupBoxes(members).forEach { canvas.drawRect(it, selectionPaint) }
                drawTransformFrame(canvas, bounds, sides = false)
                drawActionBar(canvas, selectionActionRects(bounds, groupActions.size), groupActions)
            }
        }
        picks?.takeIf { it.owner === this }?.loops?.forEach { loop ->
            lassoPath.rewind(); loop.around.forEachIndexed { i, at -> if (i == 0) lassoPath.moveTo(at.x * width, at.y * documentHeight) else lassoPath.lineTo(at.x * width, at.y * documentHeight) }
            lassoPath.close(); canvas.drawPath(lassoPath, circledPaint); canvas.drawPath(lassoPath, selectionPaint)
        }
        if (lasso.isNotEmpty()) {
            val polygon = lassoPolygon()
            lassoPath.rewind(); lassoPath.moveTo(polygon.first().x * width, polygon.first().y * documentHeight)
            for (i in 1 until polygon.size) lassoPath.lineTo(polygon[i].x * width, polygon[i].y * documentHeight)
            lassoPath.close()
            canvas.drawPath(lassoPath, selectionPaint)
        }
        if (mode == CanvasMode.FreeZoom) {
            val start = freeZoomStart; val end = freeZoomEnd
            if (start != null && end != null) canvas.drawRect(
                minOf(start.x, end.x) * width, minOf(start.y, end.y) * documentHeight,
                maxOf(start.x, end.x) * width, maxOf(start.y, end.y) * documentHeight, freeZoomPaint)
        }
        zoomWindow?.let { drawZoomWindow(canvas, it) }
        eraserCursor?.takeIf { brush.eraser && eraserMode != EraserMode.Lasso }?.let {
            canvas.drawCircle(it.x * width, it.y * documentHeight, eraserWidth * width / 1200f, selectionPaint)
        }
        canvas.restore()
        if (ruler.visible) ruler.fit(width, height, resources.displayMetrics.density)
        if (ruler.visible) RulerRenderer.draw(canvas, ruler, width, height, resources.displayMetrics.density, resources.displayMetrics.xdpi / 2.54f * zoomValue)
        // A sticky note dragged past the edge: a bar on that edge says letting go moves it to the next page.
        if (draggingBlock && blockPastEdge != 0) {
            val bar = 6f * resources.displayMetrics.density
            if (blockPastEdge < 0) canvas.drawRect(0f, 0f, width.toFloat(), bar, edgeCue) else canvas.drawRect(0f, height - bar, width.toFloat(), height.toFloat(), edgeCue)
        }
    }

    override fun performClick(): Boolean { super.performClick(); return true }

    private fun coverBoxes() = blockContent.filter { block -> block.kind == InkBlock.Cover && layers.any { it.id == block.layerId && it.visible } }
        .sortedBy { it.z }.map { StudyCovers.Box(it.id, it.x, it.y, it.width, it.height) }

    /** While studying, a tap (pen or finger) on a cover reveals or hides it; a gesture starting elsewhere writes as usual. */
    private fun handleCoverTap(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val at = position(event.x, event.y)
                coverTap = StudyCovers.hit(coverBoxes(), at.x, at.y); coverTapStart = Offset(event.x, event.y)
            }
            MotionEvent.ACTION_UP -> {
                val id = coverTap ?: return false
                coverTap = null
                if ((Offset(event.x, event.y) - coverTapStart).getDistance() <= ViewConfiguration.get(context).scaledTouchSlop * 2) { performClick(); onCoverTapped(id) }
                return true
            }
            MotionEvent.ACTION_CANCEL -> { val had = coverTap != null; coverTap = null; return had }
        }
        return coverTap != null
    }

    /** Cover mode: drag a box over what to hide. A second finger calls the box off. */
    private fun handleCoverDrag(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { finishGesture(); coverStart = position(event.x, event.y); coverEnd = coverStart }
            MotionEvent.ACTION_MOVE -> if (coverStart != null) { coverEnd = position(event.x, event.y); postInvalidateOnAnimation() }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> { coverStart = null; coverEnd = null; postInvalidateOnAnimation() }
            MotionEvent.ACTION_UP -> {
                val start = coverStart; val end = position(event.x, event.y)
                coverStart = null; coverEnd = null
                if (start != null) StudyCovers.dragged(start.x, start.y, end.x, end.y, clampY = !infiniteCanvas).let { if (it != null) addCover(it) else coverTapped(start.x, start.y) }
                postInvalidateOnAnimation()
            }
        }
        return true
    }

    /**
     * Covers the lassoed ink, or the selected text or picture, with a study cover (a flashcard), with a small margin, and
     * lets the selection go. Returns false when nothing is selected or the layer cannot take it.
     */
    fun coverSelection(): Boolean {
        val inkBounds = selectionBounds()
        val bounds = inkBounds ?: selectedObjectBounds()?.let { RectF(it).apply { inset(-8f, -8f) } } ?: return false
        if (width <= 0 || documentHeight <= 0 || !editable(activeLayerId)) { onCoverRefused(); return false }
        finishGesture()
        val x = bounds.left / width; val y = bounds.top / documentHeight
        addCover(floatArrayOf(x, y, (bounds.right / width - x).coerceAtLeast(StudyCovers.MIN_SIDE), (bounds.bottom / documentHeight - y).coerceAtLeast(StudyCovers.MIN_SIDE)))
        selectedStrokeIds = emptySet(); onSelectionChanged(emptySet())
        if (inkBounds == null) deselectObject()
        return true
    }

    /** A tap covers the answer under it: a text, or the line of writing. On a cover just made it takes that off again; one with a review stays. */
    private fun coverTapped(x: Float, y: Float) {
        if (width <= 0 || documentHeight <= 0) return
        val under = blockContent.lastOrNull { it.kind == InkBlock.Cover && editable(it.layerId) && x in it.x..it.x + it.width && y in it.y..it.y + it.height }
        if (under != null) {
            if (under.review.isEmpty()) { blockContent = blockContent.filterNot { it.id == under.id }; contentChanged(); onBlocksChanged(blockContent, strokes, texts, images) }
            return
        }
        val ratio = documentHeight.toFloat() / width
        val text = texts.lastOrNull { text -> layers.any { it.id == text.layerId && it.visible } && textBounds(text).apply { inset(-width * .012f, -width * .012f) }.contains(x * width, y * documentHeight) }
        val box = if (text != null) textBounds(text).let { StudyCovers.padded(it.left / width, it.top / documentHeight, it.right / width, it.bottom / documentHeight, ratio) }
            else StudyCovers.around(strokeIndex.near(strokes, 0f, y, 1f, y, .15f).filter { s -> layers.any { it.id == s.layerId && it.visible } }.map { it.bounds }, x, y, ratio)
        box?.let(::addCover)
    }

    private fun addCover(box: FloatArray) {
        if (!editable(activeLayerId)) { onCoverRefused(); return }
        // Above the ink, so a version that draws a cover as a plain box still hides the writing under it.
        val z = maxOf(PageOrder.INK, blockContent.filter { it.layerId == activeLayerId }.maxOfOrNull { it.z } ?: 0f) + 1f
        val cover = InkBlock(kind = InkBlock.Cover, x = box[0], y = box[1], width = box[2], height = box[3], layerId = activeLayerId,
            fill = CoverFill, headerRow = false, headerColumn = false, borderColor = CoverFill, z = z)
        blockContent = blockContent + cover; contentChanged()
        onBlocksChanged(blockContent, strokes, texts, images)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.pointerCount == 0) return true
        val penTouching = (0 until event.pointerCount).any { isStylus(event.getToolType(it)) }
        if (penTouching) { penProximity.touched(event.eventTime); penButtonsChanged(event) }
        if (penTouching && event.actionMasked == MotionEvent.ACTION_DOWN && !hoverStroke) { endHoverActions(event); keepPenKeys() }
        if (penPanning && penTouching && !hoverStroke) {
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> penPanTo(event.rawX, event.rawY)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { endPenPan(); activePointerId = MotionEvent.INVALID_POINTER_ID }
            }
            return true
        }
        if (hold.touch(event)) return true
        if (event.actionMasked == MotionEvent.ACTION_DOWN) palmGesture = !penTouching && penProximity.near(event.eventTime)
        penState?.let { if (shareGesture(it, event, penTouching)) return true }
        if (palmGesture && !penTouching) {
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) palmGesture = false
            return true
        }
        if (studying && handleCoverTap(event)) return true
        if (!studying && foldTap(event)) return true
        if (videoTap(event)) return true
        if (spelling.touch(event) { if (selectedStrokeIds.isEmpty() && selectedObjectId == null && !(mode == CanvasMode.Write && isStylus(event.getToolType(0)))) position(event.x, event.y).let { spelling.at(it.x, it.y, width, documentHeight, zoomValue) } else null }) return true
        if (ruler.visible && handleRulerTouch(event)) { penState?.grabbed = true; return true }
        when (event.actionMasked) {
            MotionEvent.ACTION_UP -> if (releaseTap != null) { releaseTap = null; heldInk = false; selectedStrokeIds = emptySet(); onSelectionChanged(emptySet()) }
            MotionEvent.ACTION_MOVE -> releaseTap?.let { if (hypot(event.x - it.x, event.y - it.y) > ViewConfiguration.get(context).scaledTouchSlop) releaseTap = null }
            else -> releaseTap = null
        }
        if (connect.touch(event, group == null && !studying && connectMode)) return true
        if (infiniteCanvas) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    pinStart = Offset(event.x, event.y)
                    // A held pen erases when it is asked to; pins are then added in Pan or by a finger that does not write.
                    val erases = holdErases && mode == CanvasMode.Write && (fingerDrawing || isStylus(event.getToolType(0)))
                    pinPending = mode in listOf(CanvasMode.Write, CanvasMode.Pan) && !brush.eraser && !erases && position(event.x, event.y).let { onPaper(it) && blankAt(it) }
                    if (pinPending) postDelayed(addPinRunnable, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> if ((Offset(event.x, event.y)-pinStart).getDistance() > ViewConfiguration.get(context).scaledTouchSlop) { pinPending = false; removeCallbacks(addPinRunnable) }
                MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { pinPending = false; removeCallbacks(addPinRunnable) }
            }
        }
        if (mode == CanvasMode.ColorPicker) {
            if (event.actionMasked == MotionEvent.ACTION_UP) {
                val point = position(event.x, event.y)
                if (onPaper(point)) {
                    val bitmap = android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)
                    try {
                        val sampleCanvas = Canvas(bitmap)
                        sampleCanvas.translate(-point.x * width, -point.y * documentHeight)
                        NotebookRenderer.drawPage(sampleCanvas, NotebookPage(strokes = strokes, texts = texts, images = images, layers = layers, template = template, paperColor = paperColor), width, documentHeight, context.filesDir, allowImageDecode = false, imageBitmaps = imageBitmaps)
                        onColorPicked(bitmap.getPixel(0, 0))
                    } finally { bitmap.recycle() }
                }
            }
            return true
        }
        if (mode == CanvasMode.ZoomWindow) return handleZoomWindowTouch(event)
        if (mode == CanvasMode.Cover) return handleCoverDrag(event)
        if (mode == CanvasMode.FreeZoom) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    finishGesture(); freeZoomStart = position(event.x, event.y); freeZoomEnd = freeZoomStart
                }
                MotionEvent.ACTION_MOVE -> if (freeZoomStart != null) {
                    freeZoomEnd = position(event.x, event.y); postInvalidateOnAnimation()
                }
                MotionEvent.ACTION_UP -> {
                    val start = freeZoomStart; val end = position(event.x, event.y)
                    freeZoomStart = null; freeZoomEnd = null
                    if (start != null) {
                        val left = minOf(start.x, end.x); val right = maxOf(start.x, end.x)
                        val top = minOf(start.y, end.y); val bottom = maxOf(start.y, end.y)
                        if (right - left > .025f && bottom - top > .025f) {
                            val factor = max(width / ((right - left) * width), height / ((bottom - top) * documentHeight))
                            zoomValue = (zoomValue * factor).coerceIn(minZoom, 5f)
                            panX = width / 2f - ((left + right) / 2f) * width * zoomValue
                            panY = height / 2f - ((top + bottom) / 2f) * documentHeight * zoomValue
                            constrainPan(); onZoomChanged(zoomValue)
                        }
                    }
                    postInvalidateOnAnimation()
                }
                MotionEvent.ACTION_CANCEL -> { freeZoomStart = null; freeZoomEnd = null; postInvalidateOnAnimation() }
            }
            return true
        }
        if (event.actionMasked == MotionEvent.ACTION_DOWN && event.pointerCount == 1) {
            val point = position(event.x, event.y)
            val x = point.x * width; val y = point.y * documentHeight
            val hit = layers.asReversed().asSequence().filter { it.visible && !it.locked }.mapNotNull { layer ->
                texts.asReversed().firstOrNull { it.kind != "plain" && it.layerId == layer.id && textBounds(it).contains(x, y) }
            }.firstOrNull()
            if (hit != null) {
                finishGesture()
                embeddedTouchId = hit.id
                embeddedTouchStart = Offset(event.x, event.y)
                val bounds = textBounds(hit)
                embeddedTouchAction = hit.kind != "timestamp" && x >= bounds.right - bounds.height().coerceAtLeast(dp(34f) / zoomValue)
                if (!embeddedTouchAction) {
                    gestureMode = CanvasMode.Objects
                    lastPosition = point
                    beginObjectDrag(point)
                }
                return true
            }
        }
        embeddedTouchId?.let { id ->
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> if (!embeddedTouchAction) {
                    val point = position(event.x, event.y)
                    moveObject(point); lastPosition = point
                    postInvalidateOnAnimation()
                }
                MotionEvent.ACTION_UP -> {
                    val moved = hypot(event.x - embeddedTouchStart.x, event.y - embeddedTouchStart.y) > ViewConfiguration.get(context).scaledTouchSlop
                    if (embeddedTouchAction && !moved) texts.firstOrNull { it.id == id }?.let(onEmbeddedAction)
                    else if (!embeddedTouchAction) { publishObjects(); onLongPressSelection?.invoke(true) }
                    embeddedTouchId = null; embeddedTouchAction = false
                    postInvalidateOnAnimation()
                }
                MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                    publishObjects(); embeddedTouchId = null; embeddedTouchAction = false
                }
            }
            return true
        }
        val firstToolType = event.getToolType(0)
        val firstPointerIsMouse = firstToolType == MotionEvent.TOOL_TYPE_MOUSE
        // A finger that only scrolls still works what is selected: its buttons and handles, and dragging it.
        if (event.actionMasked == MotionEvent.ACTION_DOWN) fingerOnSelection = position(event.x, event.y).let { onSelected(it.x * width, it.y * documentHeight) }
        if (singleFingerVerticalSwipe && !fingerOnSelection && event.pointerCount == 1 && !isStylus(firstToolType) && !firstPointerIsMouse) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    fingerSwipeStartY = event.y; fingerSwipeLastY = event.y; fingerSwipeActive = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!fingerSwipeActive && kotlin.math.abs(event.y - fingerSwipeStartY) > dp(8f)) fingerSwipeActive = true
                    if (fingerSwipeActive && penState == null) onVerticalFingerScroll?.invoke(fingerSwipeLastY - event.y)
                    fingerSwipeLastY = event.y
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    // A tap beside what is selected lets it go.
                    if (event.actionMasked == MotionEvent.ACTION_UP && !fingerSwipeActive && event.eventTime - event.downTime < ViewConfiguration.getLongPressTimeout()) {
                        if (selectedObjectId != null || selectedBlockId != null) deselectObject()
                        if (heldInk && selectedStrokeIds.isNotEmpty()) { heldInk = false; selectedStrokeIds = emptySet(); onSelectionChanged(emptySet()) }
                    }
                    if (fingerSwipeActive && penState == null) onVerticalFingerScrollEnd?.invoke(); fingerSwipeActive = false
                }
            }
            return true
        }
        val canceled = event.flags and MotionEvent.FLAG_CANCELED != 0
        // Android 13+ marks a palm it rejected with FLAG_CANCELED. When that pointer isn't the one writing (a palm beside the
        // pen), only that pointer is dropped: the stroke in progress stays.
        if (canceled && event.actionMasked == MotionEvent.ACTION_POINTER_UP && event.getPointerId(event.actionIndex) != activePointerId) return true
        if (event.actionMasked == MotionEvent.ACTION_CANCEL || canceled) {
            abortGesture()
            if (penState == null) onVerticalFingerScrollEnd?.invoke()
            return true
        }
        // Finger gestures navigate only. A palm landing beside an active pen must not move the page.
        val hasPen = (0 until event.pointerCount).any { isStylus(event.getToolType(it)) }
        if ((event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) &&
            isStylus(event.getToolType(event.actionIndex))) onPenDown?.invoke()
        if (!hasPen && pinchToZoomEnabled) scaler.onTouchEvent(event)
        if (!hasPen && event.pointerCount > 1) {
            val focus = multiTouchFocus(event)
            if (!multitouch) {
                // The two fingers of a pinch never land together. A finger that had barely moved, or had only just landed, when the
                // second one joined was starting that pinch or a scroll: it leaves no dot and erases nothing.
                if (fingerStroke && (barelyMoved() || event.eventTime - event.downTime <= PINCH_JOIN_MS)) abortGesture()
                finishGesture(); multitouch = true; previousMultiFocus = focus; multiAxis = 0; multiTravel = Offset.Zero
                previousMultiRawX = focus.x + (event.rawX - event.getX(0))
                multiStartZoom = zoomValue; multiStartPan = Offset(panX, panY)
            } else if (event.actionMasked == MotionEvent.ACTION_MOVE && penState == null) {
                val deltaX = focus.x - previousMultiFocus.x
                val deltaY = focus.y - previousMultiFocus.y
                previousMultiFocus = focus
                val rawFocusX = focus.x + (event.rawX - event.getX(0))
                val rawDeltaX = rawFocusX - previousMultiRawX; previousMultiRawX = rawFocusX
                multiTravel += Offset(rawDeltaX, deltaY)
                if (multiAxis == 0 && hypot(multiTravel.x, multiTravel.y) > dp(10f))
                    multiAxis = if (kotlin.math.abs(multiTravel.x) > kotlin.math.abs(multiTravel.y) * 1.15f) 1 else 2
                // In stacked-page/scroll mode, a two-finger vertical drag moves
                // through pages. Pinching and horizontal two-finger panning keep
                // their existing canvas behavior.
                val scrollThreshold = dp(2f)
                if (!infiniteCanvas && !twoFingerVerticalScroll && onPageDrag != null && multiStartZoom <= 1.01f && (pageDragging || multiAxis == 1)) {
                    // Single-page layout, not zoomed in: a two-finger sideways drag moves the page (works with finger drawing on).
                    if (!pageDragging) {
                        // Undo the small zoom the pinch detector applied before the drag direction was known.
                        pageDragging = true; pageDragX = multiTravel.x
                        if (zoomValue != multiStartZoom) { zoomValue = multiStartZoom; panX = multiStartPan.x; panY = multiStartPan.y; constrainPan(); onZoomChanged(zoomValue); postInvalidateOnAnimation() }
                    } else pageDragX += rawDeltaX
                    onPageDrag?.invoke(pageDragX, false)
                } else if (!infiniteCanvas && twoFingerVerticalScroll && kotlin.math.abs(deltaY) > kotlin.math.abs(deltaX) * 1.15f && kotlin.math.abs(deltaY) > scrollThreshold) {
                    onVerticalFingerScroll?.invoke(-deltaY)
                } else {
                    panX += deltaX
                    panY += deltaY
                    constrainPan(); onZoomChanged(zoomValue); postInvalidateOnAnimation()
                }
            }
            return true
        }
        if (multitouch) {
            if (event.actionMasked == MotionEvent.ACTION_UP) { multitouch = false; endPageDrag(true); if (penState == null) onVerticalFingerScrollEnd?.invoke() }
            return true
        }
        val restart = if (event.actionMasked == MotionEvent.ACTION_MOVE && restartPointer != MotionEvent.INVALID_POINTER_ID) event.findPointerIndex(restartPointer) else -1
        if (restart >= 0) restartPointer = MotionEvent.INVALID_POINTER_ID
        val action = if (restart >= 0) MotionEvent.ACTION_POINTER_DOWN else event.actionMasked
        val index = if (restart >= 0) restart else event.actionIndex.coerceIn(0, event.pointerCount - 1)
        val stylus = isStylus(event.getToolType(index))
        val mouse = event.getToolType(index) == MotionEvent.TOOL_TYPE_MOUSE
        if (group != null && action != MotionEvent.ACTION_POINTER_DOWN && action != MotionEvent.ACTION_POINTER_UP && groupTouch(event, action, index)) return true
        when (action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (action == MotionEvent.ACTION_POINTER_DOWN && !stylus) return true
                // A finger still writing when the pen touches is the hand resting on the screen: its ink is dropped, not kept.
                if (stylus && fingerStroke && activePointerId != MotionEvent.INVALID_POINTER_ID) {
                    activePoints.clear(); ink.clearLive(); if (Build.VERSION.SDK_INT >= 29) frontInk?.cancelActive()
                }
                finishGesture()
                if (stylus) dropPalmStrokes(event.eventTime)
                fingerStroke = !stylus && !mouse
                // When zoomed, a single finger moves the page by default; the stylus
                // remains dedicated to writing. Pan mode can still move with either tool.
                val point = position(event.getX(index), event.getY(index))
                val bounds = selectionBounds()
                // The eraser never grabs a selection: a just-drawn shape stays selected and must still be erasable.
                val selectionTool = mode == CanvasMode.Lasso || mode == CanvasMode.MoveSelection || (mode == CanvasMode.Write && !brush.eraser) || mode == CanvasMode.Shape
                val px = point.x * width; val py = point.y * documentHeight
                // A fixed 30dp hit radius can cover the entire selection on a dense
                // display. Keep a central drag region even for small/flat shapes.
                val threshold = minOf(dp(30f) / zoomValue,
                    bounds?.let { minOf(it.width(), it.height()) * .3f } ?: Float.MAX_VALUE)
                if (selectionTool && bounds != null && selectedStrokeIds.isNotEmpty()) {
                    val actions = strokeActions
                    val action = selectionActionRects(bounds, actions.size, strokeBarGap).indexOfFirst { it.contains(px, py) }
                    if (action >= 0) { applySelectionAction(actions[action]); return true }
                }
                val handles = bounds?.let { b -> listOf(
                    Offset(b.left, b.top) to Offset(b.right, b.bottom), Offset(b.right, b.top) to Offset(b.left, b.bottom),
                    Offset(b.right, b.bottom) to Offset(b.left, b.top), Offset(b.left, b.bottom) to Offset(b.right, b.top),
                ) }.orEmpty()
                val handle = handles.minByOrNull { (corner, _) -> hypot(px - corner.x, py - corner.y) }
                // A connector has only its two ends: its size comes from the shapes it joins.
                val frame = selectionTool && connect.connector() == null
                resizingSelection = frame && handle != null && hypot(px - handle.first.x, py - handle.first.y) <= threshold
                if (resizingSelection && handle != null) {
                    // Handles sit outside the ink; keep the opposite content corner fixed.
                    resizePivot = Offset(
                        if (handle.second.x < bounds!!.centerX()) bounds.left + 8f else bounds.right - 8f,
                        if (handle.second.y < bounds.centerY()) bounds.top + 8f else bounds.bottom - 8f)
                    resizeVector = Offset(px - resizePivot.x, py - resizePivot.y)
                }
                val rotateHandle = bounds?.let(::rotateKnob)
                rotatingSelection = frame && !resizingSelection && rotateHandle != null &&
                    hypot(px - rotateHandle.x, py - rotateHandle.y) <= dp(20f) / zoomValue
                if (rotatingSelection && bounds != null) {
                    rotatePivot = Offset(bounds.centerX(), bounds.centerY())
                    rotateStartAngle = kotlin.math.atan2(py - rotatePivot.y, px - rotatePivot.x)
                }
                if (frame && bounds != null && !resizingSelection && !rotatingSelection) {
                    val reach = dp(24f) / zoomValue
                    // The middle always moves: on a small or flat selection (one written line) the side grips would cover it.
                    val middle = RectF(bounds).apply { inset(minOf(reach, bounds.width() * .3f), minOf(reach, bounds.height() * .3f)) }
                    if (!middle.contains(px, py)) when {
                        hypot(px - bounds.left, py - bounds.centerY()) <= reach -> { stretchAxis = 1; stretchPivot = bounds.right - 8f; stretchStart = px }
                        hypot(px - bounds.right, py - bounds.centerY()) <= reach -> { stretchAxis = 1; stretchPivot = bounds.left + 8f; stretchStart = px }
                        hypot(px - bounds.centerX(), py - bounds.top) <= reach -> { stretchAxis = 2; stretchPivot = bounds.bottom - 8f; stretchStart = py }
                        hypot(px - bounds.centerX(), py - bounds.bottom) <= reach -> { stretchAxis = 2; stretchPivot = bounds.top + 8f; stretchStart = py }
                    }
                }
                // Like a selected shape: a selected sticker, note, image or text is grabbed in any tool;
                // touching elsewhere lets it go and the tool works as usual.
                val objectSelected = selectedObjectId != null || selectedBlockId != null
                val objectGrab = objectSelected && mode != CanvasMode.Objects && selectionTool && hitsSelectedObject(px, py)
                if (objectSelected && mode != CanvasMode.Objects && !objectGrab) deselectObject()
                if (objectGrab) { resizingSelection = false; rotatingSelection = false; stretchAxis = 0 }
                // The box around an arrow with corners is mostly empty paper: an arrow is held by its line or its words.
                val connector = connect.connector()
                val onSelection = bounds?.contains(px, py) == true && (connector == null || connect.holds(connector, Offset(px, py)))
                if (!stylus && (objectGrab || (selectionTool && selectedStrokeIds.isNotEmpty() && onSelection) || resizingSelection || rotatingSelection || stretchAxis != 0)) penState?.grabbed = true
                val selectionDrag = !objectGrab && selectedStrokeIds.isNotEmpty() && selectionTool &&
                    (resizingSelection || rotatingSelection || stretchAxis != 0 || mode == CanvasMode.MoveSelection || onSelection)
                if (heldInk && selectedStrokeIds.isNotEmpty() && !selectionDrag && mode == CanvasMode.Write && (stylus || mouse || fingerDrawing)) { heldInk = false; selectedStrokeIds = emptySet(); onSelectionChanged(emptySet()) }
                // With finger writing off, one finger swipes the page in every tool where a finger can't draw anyway
                // (the eraser, lasso, shapes and fill too), unless it is grabbing a selection or an object.
                // A finger that does not draw still lets go of a shape or an arrow with a tap beside it.
                if (!stylus && !mouse && !fingerDrawing && !selectionDrag && !objectGrab && selectionTool && (connector != null || connect.shape() != null || (heldInk && selectedStrokeIds.isNotEmpty())))
                    releaseTap = Offset(event.getX(index), event.getY(index))
                val swipeMode = mode == CanvasMode.Write || ((mode == CanvasMode.Lasso || mode == CanvasMode.Shape || mode == CanvasMode.Fill) && !selectionDrag && !objectGrab)
                val pageSwipeGesture = singlePageFingerSwipeEnabled && !fingerDrawing && swipeMode
                val panByFinger = !stylus && !mouse && !fingerDrawing && !selectionDrag && !objectGrab && (infiniteCanvas || zoomValue > 1.01f || pageScrolls)
                if (!stylus && !mouse && !fingerDrawing && !selectionDrag && !objectGrab && !pageSwipeGesture && mode != CanvasMode.Pan && !panByFinger) return true
                if ((stylus || fingerDrawing) && !hoverStroke) requestUnbufferedDispatch(event)
                activePointerId = event.getPointerId(index); activeBrush = brush
                gestureMode = if (objectGrab) CanvasMode.Objects else if (selectionDrag) CanvasMode.MoveSelection else if (panByFinger) CanvasMode.Pan else mode
                horizontalSwipeTracking = pageSwipeGesture && !stylus && !mouse
                horizontalSwipeConsumed = false
                horizontalSwipeStart = Offset(event.getX(index), event.getY(index))
                pageDragStartRawX = rawX(event, index)
                val pageWidth = width * zoomValue
                val widerThanView = !documentZoom && pageWidth > width + 1f
                swipeTurnsBack = !widerThanView || panX >= -1f
                swipeTurnsForward = !widerThanView || panX <= width - pageWidth + 1f
                // A hardware eraser must erase even if a shape or lasso was selected.
                val hold = if (stylus && gestureMode == CanvasMode.Write) penButtonTracker.holdAt(event, penButtons) else PenHoldAction.None
                if (event.getToolType(index) == MotionEvent.TOOL_TYPE_ERASER || hold == PenHoldAction.Erase) {
                    activeBrush = brushes.first { it.eraser }; gestureMode = CanvasMode.Write
                }
                // Holding the pen's button for the lasso selects with this stroke, then the tool stays as it was.
                if (hold == PenHoldAction.Lasso) gestureMode = CanvasMode.Lasso
                // Holding it for Pan moves the page with the pen until it lifts.
                if (hold == PenHoldAction.Pan) { penPanning = true; penPanLast = Offset(event.rawX, event.rawY); return true }
                if ((gestureMode == CanvasMode.Write && (activeBrush.eraser || connector != null)) || (gestureMode == CanvasMode.Shape && !selectionDrag)) { selectedStrokeIds = emptySet(); onSelectionChanged(emptySet()) }
                engageRuler(event.getX(index), event.getY(index))
                lastPosition = gesturePosition(event.getX(index), event.getY(index))
                lastSampleTime = event.eventTime
                // Decided once, where the stroke starts, so the live ink and the saved stroke agree.
                if (gestureMode == CanvasMode.Write && !activeBrush.eraser) inkAt(lastPosition, activeBrush.color).let { if (it != activeBrush.color) activeBrush = activeBrush.copy(color = it) }
                // Page navigation is allowed with finger drawing off, but must
                // never start an ink segment (even for taps or vertical drags).
                if (horizontalSwipeTracking) return true
                if (gestureMode == CanvasMode.Pan) return true
                if (gestureMode == CanvasMode.Objects) beginObjectDrag(lastPosition)
                if (gestureMode == CanvasMode.Lasso || gestureMode == CanvasMode.MoveSelection) {
                    movingSelection = selectionDrag
                    if (movingSelection) { dragBaseline = strokes; dragTexts = textContent; dragOrigin = lastPosition }
                    else if (gestureMode == CanvasMode.Lasso) { selectedStrokeIds = emptySet(); onSelectionChanged(emptySet()); lasso.clear() }
                }
                sample(lastPosition, if (stylus) event.getPressure(index) else 1f, event.eventTime,
                    if (stylus) event.getAxisValue(MotionEvent.AXIS_TILT, index) else 0f)
            }
            MotionEvent.ACTION_MOVE -> {
                val pointer = event.findPointerIndex(activePointerId)
                if (pointer < 0) return true
                if (horizontalSwipeTracking && !horizontalSwipeConsumed) {
                    val dx = event.getX(pointer) - horizontalSwipeStart.x
                    val dy = event.getY(pointer) - horizontalSwipeStart.y
                    val threshold = dp(56f)
                    val sideways = kotlin.math.abs(dx) > ViewConfiguration.get(context).scaledTouchSlop && kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.35f
                    if (!pageDragging && sideways && !(if (dx > 0f) swipeTurnsBack else swipeTurnsForward)) {
                        // Zoomed in with page left on that side: the swipe pans instead of turning the page.
                        horizontalSwipeTracking = false; gestureMode = CanvasMode.Pan
                        lastPosition = Offset(event.getX(pointer), event.getY(pointer)); return true
                    }
                    if (onPageDrag != null && (pageDragging || (kotlin.math.abs(dx) > ViewConfiguration.get(context).scaledTouchSlop &&
                            kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.35f))) {
                        pageDragging = true
                        pageDragX = rawX(event, pointer) - pageDragStartRawX; onPageDrag?.invoke(pageDragX, false); return true
                    }
                    if (pageScrolls && !pageDragging && kotlin.math.abs(dy) > ViewConfiguration.get(context).scaledTouchSlop && kotlin.math.abs(dy) > kotlin.math.abs(dx) * 1.35f) {
                        // A vertical finger drag scrolls a page that is taller than the window instead of waiting for a page swipe.
                        horizontalSwipeTracking = false; gestureMode = CanvasMode.Pan
                        lastPosition = Offset(event.getX(pointer), event.getY(pointer)); return true
                    }
                    if (kotlin.math.abs(dx) >= threshold && kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.35f) {
                        horizontalSwipeConsumed = true; horizontalSwipeTracking = false
                        activePoints.clear(); ink.clearLive(); if (Build.VERSION.SDK_INT >= 29) frontInk?.cancelActive()
                        shapeStart = null; shapeEnd = null; activePointerId = MotionEvent.INVALID_POINTER_ID
                        onHorizontalFingerSwipe?.invoke(if (dx < 0f) 1 else -1)
                        postInvalidateOnAnimation(); return true
                    }
                    return true
                }
                // A selection that moves is placed from where the drag began: of the points a frame brings only the last one shows, and
                // following every one (with the arrows joined to it) fell behind the pen. A light touch still counts: it starts the drag anew.
                fun firm(history: Int) = !isStylus(event.getToolType(pointer)) || (if (history < event.historySize) event.getHistoricalPressure(pointer, history) else event.getPressure(pointer)) > threshold
                for (history in 0 until event.historySize) if (!(movingSelection && firm(history) && firm(history + 1))) sample(
                    gesturePosition(event.getHistoricalX(pointer, history), event.getHistoricalY(pointer, history)),
                    if (isStylus(event.getToolType(pointer))) event.getHistoricalPressure(pointer, history) else 1f,
                    event.getHistoricalEventTime(history),
                    if (isStylus(event.getToolType(pointer))) event.getHistoricalAxisValue(MotionEvent.AXIS_TILT, pointer, history) else 0f,
                )
                sample(gesturePosition(event.getX(pointer), event.getY(pointer)), if (isStylus(event.getToolType(pointer))) event.getPressure(pointer) else 1f,
                    event.eventTime, if (isStylus(event.getToolType(pointer))) event.getAxisValue(MotionEvent.AXIS_TILT, pointer) else 0f)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> if (event.getPointerId(index) == activePointerId) {
                // ACTION_UP coordinates may jump while the pen leaves proximity; never append them.
                finishGesture()
                horizontalSwipeTracking = false; horizontalSwipeConsumed = false; endPageDrag(true)
                if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
            }
        }
        parent?.requestDisallowInterceptTouchEvent(true)
        // While Ink's front-buffered layer shows the stroke being written, the page underneath doesn't change, so it isn't
        // redrawn on every move (on a dense page that replay is what made new strokes lag). The window still draws a frame,
        // through framePump, so compositors that need one show the wet stroke as it is written.
        if (!(event.actionMasked == MotionEvent.ACTION_MOVE && Build.VERSION.SDK_INT >= 29 && frontInk?.hasActive == true)) postInvalidateOnAnimation()
        else framePump.postInvalidateOnAnimation()
        return true
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        if (event.pointerCount > 0 && isStylus(event.getToolType(0))) {
            penProximity.hovered(event.eventTime) // the hand is about to rest on the screen
            if (event.actionMasked == MotionEvent.ACTION_HOVER_ENTER) keepPenKeys()
            penButtonsChanged(event)
            if (activePointerId != MotionEvent.INVALID_POINTER_ID && !hoverErasing) return true
            // "Work while hovering": a held button set to erase or pan works without the nib on the screen.
            val hoverHold = if (mode == CanvasMode.Write) penButtonTracker.hoverHoldAt(event, penButtons) else PenHoldAction.None
            if (hoverHold != PenHoldAction.Pan) endPenPan()
            if (hoverHold != PenHoldAction.Erase && hoverErasing) { hoverErasing = false; hoverStroke(event, MotionEvent.ACTION_UP) }
            when (hoverHold) {
                PenHoldAction.Pan -> if (penPanning) penPanTo(event.rawX, event.rawY) else { penPanning = true; penPanLast = Offset(event.rawX, event.rawY) }
                PenHoldAction.Erase -> if (hoverErasing) hoverStroke(event, MotionEvent.ACTION_MOVE) else { hoverErasing = true; hoverStroke(event, MotionEvent.ACTION_DOWN) }
                else -> {}
            }
            eraserCursor = if (event.actionMasked == MotionEvent.ACTION_HOVER_EXIT) null else position(event.x, event.y)
            postInvalidateOnAnimation()
            return true
        }
        return super.onHoverEvent(event)
    }
    private fun isStylus(type: Int) = type == MotionEvent.TOOL_TYPE_STYLUS || type == MotionEvent.TOOL_TYPE_ERASER
    private fun multiTouchFocus(event: MotionEvent): Offset {
        var x = 0f
        var y = 0f
        for (index in 0 until event.pointerCount) { x += event.getX(index); y += event.getY(index) }
        return Offset(x / event.pointerCount, y / event.pointerCount)
    }

    private class LightSample(val point: Offset, val raw: Float, val time: Long, val tilt: Float)
    /** Samples under the [threshold] in the middle of a stroke, kept until it is clear whether the pen presses on (see [holdLight]). */
    private val lightSamples = ArrayList<LightSample>()

    /**
     * The pen is often light for a moment on the curves of a small "8" or "S", and ending the stroke there left gaps
     * (issue #28). Such samples wait: when the pen presses again soon they join the stroke, and when it lifts they are
     * dropped, so a stroke gets no tail. True: the sample waits.
     */
    private fun holdLight(point: Offset, raw: Float, eventTime: Long, rawTilt: Float): Boolean {
        if (activePoints.isEmpty() || gestureMode != CanvasMode.Write || activeBrush.eraser) { lightSamples.clear(); return false }
        val onPage = point.x.isFinite() && point.y.isFinite() && onPaper(point)
        val soon = lightSamples.isEmpty() || eventTime - lightSamples.first().time <= LIGHT_MS
        if (onPage && soon && raw > threshold) {
            val waiting = lightSamples.toList(); lightSamples.clear()
            waiting.forEach { sample(it.point, it.raw, it.time, it.tilt, light = true) }
            return false
        }
        if (onPage && soon && raw > threshold * LIGHT_PART) { lightSamples += LightSample(point, raw, eventTime, rawTilt); return true }
        // Too long or too light: that was the end of the stroke, and a firm sample begins the next one.
        if (lightSamples.isNotEmpty()) { lightSamples.clear(); commitSegment() }
        return false
    }

    /** [light]: a sample under the threshold that belongs to the stroke all the same. */
    private fun sample(point: Offset, raw: Float, eventTime: Long, rawTilt: Float = 0f, light: Boolean = false) {
        if (gestureMode == CanvasMode.Pan) {
            panX += point.x - lastPosition.x
            if (penState == null) panY += point.y - lastPosition.y
            constrainPan()
            onZoomChanged(zoomValue)
            lastPosition = point
            return
        }
        if (!light && holdLight(point, raw, eventTime, rawTilt)) return
        val drawingContact = gestureMode == CanvasMode.Write || gestureMode == CanvasMode.Shape
        if (!drawingContact && (raw <= threshold || !raw.isFinite())) {
            // The pressure filter covers every pen action. A hovering or too-light pen must not move,
            // resize, rotate or select anything; wait for a firmer press without ending the gesture.
            if (movingSelection && dragBaseline != null && !resizingSelection && !rotatingSelection && stretchAxis == 0 && point.x.isFinite() && point.y.isFinite()) {
                dragBaseline = strokes; dragOrigin = point
            }
            if (point.x.isFinite() && point.y.isFinite()) lastPosition = point
            return
        }
        if ((drawingContact && !light && (raw <= threshold || !raw.isFinite())) || !point.x.isFinite() || !point.y.isFinite() ||
            (!movingSelection && !onPaper(point))) {
            // A faulty stylus can keep emitting MOVE after lift. Finish this drag once
            // and wait for a new contact instead of turning the remaining MOVE into a lasso.
            if (movingSelection) activePointerId = MotionEvent.INVALID_POINTER_ID
            commitSegment(); commitShape(); finishLasso(); movingSelection = false; publishDrag(); publishObjects(); publishEdits()
            lastEraserPoint = null; eraserCursor = null; resizingSelection = false; rotatingSelection = false; stretchAxis = 0
            return
        }
        var filteredPressure = penPressure(raw, threshold, if (pressureCurveEnabled) pressureCurve else null)
        val elapsed = (eventTime - lastSampleTime).coerceAtLeast(1L).toFloat()
        val distance = hypot((point.x - lastPosition.x) * width, (point.y - lastPosition.y) * width)
        val speed = (distance / elapsed / 1.5f).coerceIn(0f, 1f) // normalize around 1500 px/s
        if (velocityCurveEnabled) filteredPressure *= curveScale(speed, velocityCurve)
        val tilt = (rawTilt / (Math.PI.toFloat() / 2f)).coerceIn(0f, 1f)
        if (tiltCurveEnabled) filteredPressure *= curveScale(tilt, tiltCurve)
        filteredPressure = filteredPressure.coerceIn(0f, 1f)
        lastSampleTime = eventTime
        // Apply pen feel only after contact rejection. Store the mapped sample for identical replay.
        val pressure = activeBrush.mapPressure(filteredPressure)
        when (gestureMode) {
            CanvasMode.Write -> {
                if (activeBrush.eraser) {
                    eraseGesture = true; eraserCursor = point
                    if (eraserMode == EraserMode.Lasso) lasso += point
                    else {
                        if (editBaseline == null) editBaseline = strokes
                        strokes = InkGeometry.erase(strokes, lastEraserPoint ?: point, point,
                            eraserWidth * width / 1200f, width.toFloat(), documentHeight.toFloat(), eraserMode == EraserMode.Stroke,
                            index = strokeIndex, editable = ::canErase)
                        lastEraserPoint = point
                    }
                } else if (editable(activeLayerId)) {
                    if (activePoints.isEmpty()) segmentStartedAt = eventTime
                    val elapsed = maxOf((eventTime - segmentStartedAt).coerceAtLeast(0), (activePoints.lastOrNull()?.elapsedMillis ?: -1L) + 1)
                    val accepted = InkPoint(point.x, point.y, pressure, elapsed)
                    activePoints += accepted
                    if (holdErases) watchEraseHold(point)
                    if (holdForShapes) watchHold(point)
                    if (Build.VERSION.SDK_INT >= 29 && (frontInk?.hasActive == true || (activePoints.size == 1 && canUseFrontInk()))) {
                        frontInk?.append(accepted, activeBrush, width, documentHeight, zoomValue, drawnPan(panX), drawnPan(panY))
                    } else ink.append(accepted, activeBrush, width.toFloat(), documentHeight.toFloat())
                }
            }
            CanvasMode.Shape -> if (editable(activeLayerId)) {
                if (shapeStart == null) shapeStart = point
                shapeEnd = point
            }
            CanvasMode.Lasso, CanvasMode.MoveSelection -> if (movingSelection) {
                val baseline = dragBaseline ?: return
                val dx = point.x - dragOrigin.x; val dy = point.y - dragOrigin.y
                // Translate from the initial snapshot; clamp the group without distortion
                // or cumulative drift, including when the pointer leaves the page.
                val plan = dragPlanFor(baseline)
                if (plan.hasSelection) {
                    val minX = plan.minX; val maxX = plan.maxX
                    val minY = plan.minY; val maxY = plan.maxY
                    if (stretchAxis != 0) {
                        val current = if (stretchAxis == 1) point.x * width else point.y * documentHeight
                        val span = stretchStart - stretchPivot
                        val factor = if (kotlin.math.abs(span) < 1f) 1f else ((current - stretchPivot) / span).coerceIn(.05f, 20f)
                        strokes = baseline.map { if (it.id in selectedStrokeIds && editable(it.layerId)) it.copy(points = it.points.map { p ->
                            if (stretchAxis == 1) {
                                val nx = (stretchPivot + (p.x * width - stretchPivot) * factor) / width
                                p.copy(x = keepX(nx))
                            } else {
                                val ny = (stretchPivot + (p.y * documentHeight - stretchPivot) * factor) / documentHeight
                                p.copy(y = keepY(ny))
                            }
                        }) else it }.let { followed(plan, it, plain = true) }
                    } else if (rotatingSelection) {
                        val delta = kotlin.math.atan2(point.y * documentHeight - rotatePivot.y, point.x * width - rotatePivot.x) - rotateStartAngle
                        val cosine = kotlin.math.cos(delta); val sine = kotlin.math.sin(delta)
                        strokes = baseline.map { if (it.id in selectedStrokeIds && editable(it.layerId)) it.copy(points = it.points.map { p ->
                            val rx = p.x * width - rotatePivot.x; val ry = p.y * documentHeight - rotatePivot.y
                            val nx = (rotatePivot.x + rx * cosine - ry * sine) / width
                            val ny = (rotatePivot.y + rx * sine + ry * cosine) / documentHeight
                            p.copy(x = keepX(nx), y = keepY(ny))
                        }) else it }.let { followed(plan, it, plain = true) }
                    } else if (resizingSelection) {
                        val current = Offset(point.x * width - resizePivot.x, point.y * documentHeight - resizePivot.y)
                        val baselineVector = resizeVector
                        val startLength = baselineVector.getDistance().coerceAtLeast(1f)
                        val scale = (current.getDistance() / startLength).coerceIn(.1f, 20f)
                        val minXPx = minX * width; val maxXPx = maxX * width
                        val minYPx = minY * documentHeight; val maxYPx = maxY * documentHeight
                        val xLimit = if (resizePivot.x <= minXPx) (width - resizePivot.x) / (maxXPx - resizePivot.x).coerceAtLeast(1f)
                            else resizePivot.x / (resizePivot.x - minXPx).coerceAtLeast(1f)
                        val yLimit = if (resizePivot.y <= minYPx) (documentHeight - resizePivot.y) / (maxYPx - resizePivot.y).coerceAtLeast(1f)
                            else resizePivot.y / (resizePivot.y - minYPx).coerceAtLeast(1f)
                        val boundedScale = if (boundless) scale else if (endlessPage) scale.coerceAtMost(minOf(xLimit, 20f).coerceAtLeast(.1f)) else scale.coerceAtMost(minOf(xLimit, yLimit, 20f).coerceAtLeast(.1f))
                        strokes = baseline.map { if (it.id in selectedStrokeIds && editable(it.layerId)) it.copy(
                            width = (it.width * boundedScale).coerceIn(.01f, 256f),
                            points = it.points.map { p ->
                                val nx = (resizePivot.x + (p.x * width - resizePivot.x) * boundedScale) / width
                                val ny = (resizePivot.y + (p.y * documentHeight - resizePivot.y) * boundedScale) / documentHeight
                                p.copy(x = keepX(nx), y = keepY(ny))
                            }) else it }.let { followed(plan, it, plain = true) }
                    } else {
                        val boundedX = if (boundless) dx else dx.coerceIn(-minX, 1f - maxX)
                        val boundedY = if (boundless) dy else if (endlessPage) dy.coerceAtLeast(-minY) else dy.coerceIn(-minY, 1f - maxY)
                        var snappedX = boundedX; var snappedY = boundedY
                        snapGuidesX = emptyList(); snapGuidesY = emptyList()
                        // Shapes line up with other shapes: edges and centres snap within 8 dp, with guide lines.
                        if (plan.snaps) {
                            val others = plan.snapTargets
                            if (others.isNotEmpty()) {
                                val box = floatArrayOf((minX + boundedX) * width, (minY + boundedY) * documentHeight, (maxX + boundedX) * width, (maxY + boundedY) * documentHeight)
                                val snap = ShapeSnap.snap(box, others, dp(8f))
                                snappedX = boundedX + snap.dx / width; snappedY = boundedY + snap.dy / documentHeight
                                if (!boundless) { snappedX = snappedX.coerceIn(-minX, 1f - maxX); snappedY = if (endlessPage) snappedY.coerceAtLeast(-minY) else snappedY.coerceIn(-minY, 1f - maxY) }
                                snapGuidesX = snap.guidesX; snapGuidesY = snap.guidesY
                            }
                        }
                        val moved = baseline.map { if (it.id in selectedStrokeIds && editable(it.layerId)) it.copy(points = it.points.map { p -> p.copy(x = p.x + snappedX, y = p.y + snappedY) }) else it }
                        // Lines and arrows touching the moved shapes keep hold of them.
                        strokes = followed(plan, StickyConnectors.follow(moved, plan.connectors, snappedX, snappedY, width.toFloat(), documentHeight.toFloat(), infiniteCanvas), plain = false)
                    }
                }
            } else if (gestureMode == CanvasMode.Lasso) lasso += point
            CanvasMode.Objects -> moveObject(point)
            CanvasMode.Fill -> if (editable(activeLayerId)) {
                val target = strokeIndex.near(strokes, point.x, point.y, point.x, point.y, fillReach()).lastOrNull { stroke ->
                    // Cheap bounds check before building a silhouette: this runs on every move.
                    if (stroke.layerId != activeLayerId || !InkGeometry.nearBounds(stroke, point, stroke.width / 600f)) return@lastOrNull false
                    val outlines = if (SolidPen.isCoded(stroke)) SolidPen.fills(stroke.points) else listOfNotNull(stroke.points.takeIf { it.isNotEmpty() &&
                        hypot((it.first().x - it.last().x) * width, (it.first().y - it.last().y) * documentHeight) < 24f })
                    outlines.any { outline -> outline.size >= 3 && InkGeometry.contains(point, outline.map { Offset(it.x, it.y) }) }
                }
                if (target != null && (!target.filled || (target.fillColor ?: target.color) != fillColor)) {
                    if (editBaseline == null) editBaseline = strokes
                    strokes = strokes.map { if (it.id == target.id) it.copy(filled = true, fillColor = fillColor) else it }
                }
            }
            CanvasMode.Pan, CanvasMode.FreeZoom, CanvasMode.ColorPicker, CanvasMode.ZoomWindow, CanvasMode.Cover -> Unit
        }
        lastPosition = point
    }
    private fun textBounds(text: InkText): RectF {
        if (text.kind != "plain") return RectF(text.x * width, text.y * documentHeight,
            (text.x + text.boxWidth.coerceIn(.08f, 1f)) * width,
            (text.y + (.055f * (text.size / 22f)).coerceIn(.035f, .16f)) * documentHeight)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = text.size * width / 600f
            typeface = InkTextTypefaces.typeface(text)
        }
        val lines = text.text.lines()
        var at = 0
        val textWidth = if (text.runs.isEmpty()) lines.maxOfOrNull { paint.measureText(it) } ?: 0f else lines.maxOf { line -> StyledWords.width(text, at, at + line.length, paint).also { at += line.length + 1 } }
        val anchor = text.x * width
        val left = when (text.alignment) { "Center" -> anchor - textWidth / 2f; "End" -> anchor - textWidth; else -> anchor }
        val right = left + textWidth
        val lineHeight = paint.fontSpacing * text.lineSpacing.coerceIn(.6f, 2.5f)
        return RectF(left, text.y * documentHeight + paint.ascent(), right, text.y * documentHeight + paint.descent() + (lines.size - 1) * lineHeight)
    }
    private fun imageBounds(image: InkImage) = RectF(image.x * width, image.y * documentHeight, (image.x + image.width) * width, (image.y + image.height) * documentHeight)
    private class ObjectTransform(val px: Float, val py: Float, val rotation: Float, val flipX: Boolean, val flipY: Boolean)
    private fun selectedObjectTransform(): ObjectTransform? {
        if (selectedObjectIsText) {
            val t = texts.firstOrNull { it.id == selectedObjectId && it.kind == "plain" } ?: return null
            return ObjectTransform(t.x * width, t.y * documentHeight, t.rotation, t.flipX, t.flipY)
        }
        val i = images.firstOrNull { it.id == selectedObjectId } ?: return null
        return ObjectTransform((i.x + i.width / 2f) * width, (i.y + i.height / 2f) * documentHeight, i.rotation, i.flipX, i.flipY)
    }
    /** Maps a page point into an object's unrotated frame, so hit tests can use its plain bounds. */
    private fun toObjectFrame(x: Float, y: Float, px: Float, py: Float, rotation: Float, flipX: Boolean, flipY: Boolean): Offset {
        val a = -Math.toRadians(rotation.toDouble())
        val dx = x - px; val dy = y - py
        val rx = (dx * kotlin.math.cos(a) - dy * kotlin.math.sin(a)).toFloat()
        val ry = (dx * kotlin.math.sin(a) + dy * kotlin.math.cos(a)).toFloat()
        return Offset(px + if (flipX) -rx else rx, py + if (flipY) -ry else ry)
    }
    /** Upright page-space box around a turned object, used to place its action bar. */
    private fun objectPageBounds(box: RectF, xf: ObjectTransform): RectF {
        val a = Math.toRadians(xf.rotation.toDouble()); val cos = kotlin.math.cos(a).toFloat(); val sin = kotlin.math.sin(a).toFloat()
        val flip = selectedObjectIsText
        val corners = listOf(Offset(box.left, box.top), Offset(box.right, box.top), Offset(box.right, box.bottom), Offset(box.left, box.bottom)).map {
            val lx = (it.x - xf.px) * if (flip && xf.flipX) -1f else 1f
            val ly = (it.y - xf.py) * if (flip && xf.flipY) -1f else 1f
            Offset(xf.px + lx * cos - ly * sin, xf.py + lx * sin + ly * cos)
        }
        return RectF(corners.minOf { it.x }, corners.minOf { it.y }, corners.maxOf { it.x }, corners.maxOf { it.y })
    }
    private fun applyObjectAction(action: CanvasAction) {
        if (action.handledByEditor) { onCanvasAction(action); return }
        val id = selectedObjectId ?: return
        if (action == CanvasAction.Delete) {
            textContent = texts.filterNot { it.id == id && it.kind == "plain" && editable(it.layerId) }
            imageContent = images.filterNot { it.id == id && editable(it.layerId) }
            contentChanged(); onObjectsChanged(texts, images); deselectObject(); return
        }
        val turn = when (action) { CanvasAction.Rotate -> 90f; CanvasAction.RotateLeft -> -90f; else -> 0f }
        val mirrorX = action == CanvasAction.MirrorX; val mirrorY = action == CanvasAction.MirrorY
        fun turned(r: Float) = ((r + turn) % 360f + 360f) % 360f
        textContent = texts.map { if (it.id == id && it.kind == "plain" && editable(it.layerId)) it.copy(rotation = turned(it.rotation), flipX = it.flipX != mirrorX, flipY = it.flipY != mirrorY) else it }
        imageContent = images.map { if (it.id == id && editable(it.layerId)) it.copy(rotation = turned(it.rotation), flipX = it.flipX != mirrorX, flipY = it.flipY != mirrorY) else it }
        contentChanged(); onObjectsChanged(texts, images)
    }
    /** Corner and side handles of an image or text box, measured along the object's own (turned) axes. */
    private fun resizeObject(point: Offset) {
        val base = objectsBaseline ?: return
        val px = point.x * width; val py = point.y * documentHeight
        if (selectedObjectIsText) {
            val t = base.first.firstOrNull { it.id == selectedObjectId } ?: return
            val ax = t.x * width; val ay = t.y * documentHeight
            val local = toObjectFrame(px, py, ax, ay, t.rotation, t.flipX, t.flipY)
            val start = hypot(objectHandleStart.x - ax, objectHandleStart.y - ay).coerceAtLeast(1f)
            val factor = (hypot(local.x - ax, local.y - ay) / start).coerceIn(.1f, 10f)
            textContent = texts.map { if (it.id == t.id) it.copy(size = (t.size * factor).coerceIn(6f, maxOf(400f, t.size))) else it }
            return
        }
        val image = base.second.firstOrNull { it.id == selectedObjectId } ?: return
        val b = imageBounds(image)
        val cx = b.centerX(); val cy = b.centerY(); val hw = b.width() / 2f; val hh = b.height() / 2f
        val local = toObjectFrame(px, py, cx, cy, image.rotation, false, false)
        val lx = local.x - cx; val ly = local.y - cy
        val (sx, sy) = when (objectHandle) { 0 -> -1 to -1; 1 -> 1 to -1; 2 -> 1 to 1; 3 -> -1 to 1; 4 -> -1 to 0; 5 -> 1 to 0; 6 -> 0 to -1; else -> 0 to 1 }
        val fixedX = -sx * hw; val fixedY = -sy * hh
        val minSize = dp(16f)
        var newW = b.width(); var newH = b.height()
        if (objectHandle < 4) {
            // Corners keep the proportions: project the pointer on the diagonal from the fixed corner.
            val dx = 2f * sx * hw; val dy = 2f * sy * hh
            val factor = (((lx - fixedX) * dx + (ly - fixedY) * dy) / (dx * dx + dy * dy).coerceAtLeast(1f))
                .coerceAtLeast(minSize / minOf(b.width(), b.height()).coerceAtLeast(1f))
            newW = b.width() * factor; newH = b.height() * factor
        } else if (sx != 0) newW = ((lx - fixedX) * sx).coerceAtLeast(minSize)
        else newH = ((ly - fixedY) * sy).coerceAtLeast(minSize)
        newW = newW.coerceAtMost(width.toFloat()); newH = newH.coerceAtMost(documentHeight.toFloat())
        // Keep the opposite corner or side where it was, also when the image is turned.
        val ox = fixedX + sx * newW / 2f; val oy = fixedY + sy * newH / 2f
        val a = Math.toRadians(image.rotation.toDouble()); val cos = kotlin.math.cos(a).toFloat(); val sin = kotlin.math.sin(a).toFloat()
        val centerX = cx + ox * cos - oy * sin; val centerY = cy + ox * sin + oy * cos
        imageContent = images.map { if (it.id == image.id) it.copy(x = (centerX - newW / 2f) / width, y = (centerY - newH / 2f) / documentHeight,
            width = newW / width, height = newH / documentHeight) else it }
    }
    private fun selectedObjectBounds(): RectF? {
        return if (selectedObjectIsText) texts.firstOrNull { it.id == selectedObjectId && layers.any { l -> l.id == it.layerId && l.visible } }?.let(::textBounds)
        else images.firstOrNull { it.id == selectedObjectId && layers.any { l -> l.id == it.layerId && l.visible } }?.let(::imageBounds)
    }
    /** The text, picture, note or table at ([x], [y]) in page pixels. */
    private fun objectAt(x: Float, y: Float, wanted: (Any) -> Boolean = { true }): Any? {
        // Front to back, so the item on top of an overlap is the one picked.
        for (layer in layers.asReversed().filter { it.visible && !it.locked }) {
            val hit = frontToBack(layer.id).firstOrNull { item ->
                wanted(item) && when (item) {
                    is InkText -> {
                        val local = if (item.kind == "plain") toObjectFrame(x, y, item.x * width, item.y * documentHeight, item.rotation, item.flipX, item.flipY) else Offset(x, y)
                        textBounds(item).apply { inset(-8f, -8f) }.contains(local.x, local.y)
                    }
                    is InkImage -> { val b = imageBounds(item); val local = toObjectFrame(x, y, b.centerX(), b.centerY(), item.rotation, false, false); b.contains(local.x, local.y) }
                    is InkBlock -> blockBounds(item).contains(x, y)
                    else -> false
                }
            }
            if (hit != null) return hit
        }
        return null
    }
    private fun beginObjectDrag(point: Offset) {
        val x = point.x * width; val y = point.y * documentHeight
        blockTouch = point
        draggingObject = false; resizingImage = false; rotatingObject = false; objectHandle = -1; draggingBlock = false; resizingBlock = false
        blockContent.firstOrNull { it.id == selectedBlockId && editable(it.layerId) }?.let { block ->
            val bounds = blockBounds(block)
            val actions = blockActions(block)
            val action = selectionActionRects(bounds, actions.size).indexOfFirst { it.contains(x, y) }
            if (action >= 0) { applyBlockAction(block, actions[action]); return }
            val handles = listOf(Offset(bounds.left, bounds.top), Offset(bounds.right, bounds.top), Offset(bounds.right, bounds.bottom), Offset(bounds.left, bounds.bottom),
                Offset(bounds.left, bounds.centerY()), Offset(bounds.right, bounds.centerY()), Offset(bounds.centerX(), bounds.top), Offset(bounds.centerX(), bounds.bottom))
            val reach = minOf(dp(24f) / zoomValue, minOf(bounds.width(), bounds.height()) * .35f)
            handles.indices.filter { hypot(x - handles[it].x, y - handles[it].y) <= reach }.minByOrNull { hypot(x - handles[it].x, y - handles[it].y) }?.let {
                blockHandle = it; startBlockDrag(block, resize = true); return
            }
        }
        // The rotation handle floats above a selected image or plain text box.
        selectedObjectTransform()?.takeIf { xf ->
            if (selectedObjectIsText) texts.any { it.id == selectedObjectId && editable(it.layerId) } else images.any { it.id == selectedObjectId && editable(it.layerId) }
        }?.let { xf ->
            val box = selectedObjectBounds() ?: return@let
            val actions = objectActions()
            val action = selectionActionRects(objectPageBounds(box, xf), actions.size).indexOfFirst { it.contains(x, y) }
            if (action >= 0) { applyObjectAction(actions[action]); return }
            val local = toObjectFrame(x, y, xf.px, xf.py, xf.rotation, selectedObjectIsText && xf.flipX, selectedObjectIsText && xf.flipY)
            val d = resources.displayMetrics.density / zoomValue
            val handles = listOf(Offset(box.left, box.top), Offset(box.right, box.top), Offset(box.right, box.bottom), Offset(box.left, box.bottom)) +
                if (selectedObjectIsText) emptyList() else listOf(Offset(box.left, box.centerY()), Offset(box.right, box.centerY()), Offset(box.centerX(), box.top), Offset(box.centerX(), box.bottom))
            val reach = minOf(22f * d, minOf(box.width(), box.height()) * .35f)
            val handle = handles.indices.filter { hypot(local.x - handles[it].x, local.y - handles[it].y) <= reach }
                .minByOrNull { hypot(local.x - handles[it].x, local.y - handles[it].y) }
            val handleY = box.top - ROTATE_HANDLE_DP * d
            if (handle == null && hypot(local.x - box.centerX(), local.y - handleY) > 20f * d) {
                // Not on a handle: fall through to moving or picking an object.
            } else if (handle != null) {
                objectHandle = handle; objectHandleStart = local; draggingObject = true; objectsBaseline = texts to images
                return
            } else {
                rotatingObject = true; draggingObject = true; objectsBaseline = texts to images
                objectRotationBase = xf.rotation
                objectRotationStart = Math.toDegrees(kotlin.math.atan2((y - xf.py).toDouble(), (x - xf.px).toDouble())).toFloat()
                return
            }
        }
        // A selected image's corner handle is checked before choosing a new object.
        val selectedTextCard = texts.firstOrNull { it.id == selectedObjectId && it.kind != "plain" && editable(it.layerId) }
        if (selectedObjectIsText && selectedTextCard != null) {
            val bounds = textBounds(selectedTextCard)
            if (hypot(x - bounds.right, y - bounds.bottom) < dp(20f) / zoomValue) {
                draggingObject = true; resizingTextCard = true; objectsBaseline = texts to images; return
            }
        }
        selectedObjectId = null; selectedBlockId = null
        when (val hit = objectAt(x, y)) {
            is InkText -> { selectedObjectId = hit.id; selectedObjectIsText = true }
            is InkImage -> { selectedObjectId = hit.id; selectedObjectIsText = false }
            is InkBlock -> selectedBlockId = hit.id
        }
        draggingObject = selectedObjectId != null
        onObjectSelectionChanged(selectedObjectId, selectedObjectIsText)
        onBlockSelectionChanged(selectedBlockId)
        if (draggingObject) objectsBaseline = texts to images
        blockContent.firstOrNull { it.id == selectedBlockId }?.let { startBlockDrag(it, resize = false) }
    }
    private fun moveObject(point: Offset) {
        if (draggingBlock) { moveBlock(point); return }
        if (!draggingObject) return
        if (objectHandle >= 0) { resizeObject(point); contentChanged(); return }
        if (rotatingObject) {
            val xf = selectedObjectTransform() ?: return
            val now = Math.toDegrees(kotlin.math.atan2((point.y * documentHeight - xf.py).toDouble(), (point.x * width - xf.px).toDouble())).toFloat()
            var angle = ((objectRotationBase + now - objectRotationStart) % 360f + 360f) % 360f
            // Settle on the straight angles so a quick turn lines up without effort.
            val straight = kotlin.math.round(angle / 90f) * 90f
            if (kotlin.math.abs(angle - straight) < 4f) angle = straight % 360f
            if (selectedObjectIsText) textContent = texts.map { if (it.id == selectedObjectId && editable(it.layerId)) it.copy(rotation = angle) else it }
            else imageContent = images.map { if (it.id == selectedObjectId && editable(it.layerId)) it.copy(rotation = angle) else it }
            contentChanged(); return
        }
        val dx = point.x - lastPosition.x; val dy = point.y - lastPosition.y
        if (selectedObjectIsText) {
            textContent = texts.map { text ->
                if (text.id != selectedObjectId || !editable(text.layerId)) text else {
                    if (boundless && !resizingTextCard) return@map text.copy(x = text.x + dx, y = text.y + dy)
                    if (endlessPage && !resizingTextCard) {
                        val bounds = textBounds(text)
                        val wide = if (text.kind == "plain") bounds.width() / width else text.boxWidth
                        val rise = if (text.kind == "plain") (text.y - bounds.top / documentHeight).coerceAtLeast(0f) else 0f
                        return@map text.copy(x = (text.x + dx).coerceIn(0f, (1f - wide).coerceAtLeast(0f)), y = (text.y + dy).coerceAtLeast(rise))
                    }
                    if (resizingTextCard && text.kind != "plain") return@map text.copy(
                        boxWidth = (text.boxWidth + dx).coerceIn(.08f, if (boundless) 1f else (1f - text.x).coerceAtLeast(.08f)),
                        size = (text.size + dy * 22f / .055f).coerceIn(14f, 64f))
                    if (text.kind != "plain") return@map text.copy(
                        x = (text.x + dx).coerceIn(0f, (1f - text.boxWidth).coerceAtLeast(0f)),
                        y = (text.y + dy).coerceIn(0f, (1f - (.055f * (text.size / 22f)).coerceIn(.035f, .16f)).coerceAtLeast(0f)))
                    val bounds = textBounds(text)
                    // Baseline coordinates differ from the glyph bounds; keep the visible glyphs on the page.
                    val minY = (text.y - bounds.top / documentHeight).coerceIn(0f, 1f)
                    val maxY = (text.y + 1f - bounds.bottom / documentHeight).coerceIn(minY, 1f)
                    text.copy(x = (text.x + dx).coerceIn(0f, (1f - bounds.width() / width).coerceAtLeast(0f)), y = (text.y + dy).coerceIn(minY, maxY))
                }
            }
        } else {
            imageContent = images.map { image ->
                if (image.id != selectedObjectId || !editable(image.layerId)) image
                else if (boundless && !resizingImage) image.copy(x = image.x + dx, y = image.y + dy)
                else if (endlessPage && !resizingImage) image.copy(x = (image.x + dx).coerceIn(0f, (1f - image.width).coerceAtLeast(0f)), y = (image.y + dy).coerceAtLeast(0f))
                else if (resizingImage) image.copy(width = (image.width + localDelta(dx, dy, image.rotation).x).coerceIn(.02f, if (boundless) 1f else (1f - image.x).coerceAtLeast(.02f)), height = (image.height + localDelta(dx, dy, image.rotation).y).coerceIn(.02f, if (infiniteCanvas) 1f else (1f - image.y).coerceAtLeast(.02f)))
                else image.copy(x = (image.x + dx).coerceIn(0f, (1f - image.width).coerceAtLeast(0f)), y = (image.y + dy).coerceIn(0f, (1f - image.height).coerceAtLeast(0f)))
            }
        }
        contentChanged()
    }
    /** A drag delta in page space, expressed along an object's rotated axes (in page-normalised units). */
    private fun localDelta(dx: Float, dy: Float, rotation: Float): Offset {
        val a = -Math.toRadians(rotation.toDouble())
        val px = dx * width; val py = dy * documentHeight
        return Offset(((px * kotlin.math.cos(a) - py * kotlin.math.sin(a)) / width).toFloat(), ((px * kotlin.math.sin(a) + py * kotlin.math.cos(a)) / documentHeight).toFloat())
    }
    private fun publishObjects() {
        val previous = objectsBaseline
        objectsBaseline = null; draggingObject = false; resizingImage = false; rotatingObject = false; objectHandle = -1; resizingTextCard = false
        publishBlocks()
        if (previous != null && (previous.first != texts || previous.second != images)) onObjectsChanged(texts, images)
    }
    private fun makeStroke(points: List<InkPoint>) = InkStroke(activeBrush.name, activeBrush.color, activeBrush.width, points, layerId = activeLayerId, engine = JetpackInkEngine.FORMAT,
        texture = activeBrush.texture, grain = activeBrush.grain, angle = activeBrush.angle, variant = activeBrush.variant)
    /** Veils each unwritten stroke with the paper's colour: drawing it again, wider and nearly opaque. */
    private fun fadeUnwritten(canvas: Canvas) {
        val paper = if (infiniteCanvas) com.allient.folio.InfinitePaper.parse(template)?.background ?: Color.WHITE
            else if (paperColor.isEmpty()) Color.WHITE else com.allient.folio.PagePaper.argb(paperColor)
        fadePaint.color = (paper and 0xFFFFFF) or (0xC4 shl 24)
        val hidden = layers.filterNot { it.visible }.map { it.id }.toSet()
        for (stroke in strokes) {
            if (stroke.id !in unwritten || stroke.layerId in hidden || stroke.points.isEmpty()) continue
            fadePaint.strokeWidth = stroke.width * width / 600f * 1.5f + dp(1.5f) / zoomValue
            val path = Path()
            stroke.points.forEachIndexed { index, point ->
                if (index == 0) path.moveTo(point.x * width, point.y * documentHeight)
                else path.lineTo(point.x * width, point.y * documentHeight)
            }
            if (stroke.points.size == 1) path.lineTo(stroke.points[0].x * width + .1f, stroke.points[0].y * documentHeight)
            canvas.drawPath(path, fadePaint)
        }
    }
    /** Restarts the hold wait whenever the pen moves more than the touch slop on screen. */
    private fun watchHold(point: Offset) {
        val moved = hypot((point.x - holdAnchor.x) * width, (point.y - holdAnchor.y) * documentHeight) * zoomValue
        if (activePoints.size > 1 && moved <= ViewConfiguration.get(context).scaledTouchSlop) return
        holdAnchor = point
        removeCallbacks(shapeHold); postDelayed(shapeHold, holdMillis)
    }
    /** Waits for the hold from the moment the pen lands; the first move past the touch slop makes the touch a stroke. */
    private fun watchEraseHold(point: Offset) {
        if (activePoints.size == 1) { removeCallbacks(eraseHold); postDelayed(eraseHold, holdMillis); return }
        val start = activePoints.first()
        val moved = hypot((point.x - start.x) * width, (point.y - start.y) * documentHeight) * zoomValue
        if (moved > ViewConfiguration.get(context).scaledTouchSlop) removeCallbacks(eraseHold)
    }
    /** Internal for tests: a detached view runs no delayed work. */
    internal fun eraseHeldTouch() {
        if (!holdErases || activePointerId == MotionEvent.INVALID_POINTER_ID || gestureMode != CanvasMode.Write || activeBrush.eraser || activePoints.isEmpty()) return
        val start = activePoints.first(); val slop = ViewConfiguration.get(context).scaledTouchSlop
        if (activePoints.any { hypot((it.x - start.x) * width, (it.y - start.y) * documentHeight) * zoomValue > slop }) return
        removeCallbacks(shapeHold)
        discardLiveStroke()
        activeBrush = brushes.first { it.eraser }; rulerSnapSide = 0
        lastEraserPoint = null; eraserCursor = lastPosition
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        postInvalidateOnAnimation()
    }
    /** How far from a stroke's box the Fill tool can still be over it (`InkGeometry.nearBounds` pads by the width). */
    private fun fillReach() = strokeIndex.widest(strokes) / 600f
    private fun pagePixels(points: List<InkPoint>) = FloatArray(points.size * 2) {
        val point = points[it / 2]
        if (it % 2 == 0) point.x * width else point.y * documentHeight
    }
    /** Internal for tests: a detached view runs no delayed work. */
    internal fun snapHeldShape() {
        if (activePointerId == MotionEvent.INVALID_POINTER_ID || gestureMode != CanvasMode.Write || activeBrush.eraser || activePoints.isEmpty()) return
        val drawn = pagePixels(activePoints)
        val least = dp(ARROW_MIN_DP) / zoomValue
        val earlier = headlessBefore()
        val arrow = if (activeBrush.name == "Highlighter") null else recognizeArrow(drawn, least)
        // The line and its head may be two strokes: then the one before becomes part of the arrow.
        val both = if (arrow != null || activeBrush.name == "Highlighter" || earlier == null) null else recognizeArrow(drawn, least, pagePixels(earlier.points))
        val outline = if (arrow != null || both != null) FloatArray(0) else recognizeShape(drawn, dp(SHAPE_MIN_DP) / zoomValue) ?: return
        // A highlighter stays a highlighter: a line keeps its colour and width, made straight; other shapes stay ink.
        if (activeBrush.name == "Highlighter" && outline.size != 4) return
        val pressures = activePoints.map { it.pressure }
        discardLiveStroke()
        val points = List(outline.size / 2) { InkPoint(outline[it * 2] / width, outline[it * 2 + 1] / documentHeight, SolidPen.EDGE) }
        val shape = if (activeBrush.name == "Highlighter") highlighterLine(outline, pressures.average().toFloat())
            else (arrow ?: both)?.let { neat -> connect.held(neat) { makeStroke(emptyList()).copy(variant = "") } } ?: makeStroke(points).copy(engine = "shape-v1", brush = "Fineliner")
        strokes = (if (both != null) strokes.filterNot { it.id == earlier!!.id } else strokes) + shape; lastWritten = shape.id to android.os.SystemClock.uptimeMillis(); onStrokesChanged(strokes)
        if (fingerStroke) rememberFingerStroke(shape)
        // The gesture is over: further movement before the pen lifts draws nothing.
        finishGesture()
    }
    /** The stroke written just before this one, by the same pen, if it can be the line or the head of an arrow. */
    private fun headlessBefore(): InkStroke? {
        val last = strokes.lastOrNull() ?: return null
        val (id, ended) = lastWritten ?: return null
        val plain = last.brush != "Highlighter" && last.points.size > 1 && last.variant.isEmpty().or(last.engine != "shape-v1") && !last.filled && last.points.drop(1).none { it.pressure == SolidPen.LIFT && last.engine == "shape-v1" }
        return last.takeIf { it.id == id && plain && it.color == activeBrush.color && it.layerId == activeLayerId && editable(it.layerId) && android.os.SystemClock.uptimeMillis() - ended <= HEAD_AFTER_MS }
    }
    /** With Straight highlighter on, a nearly straight highlighter mark as a straight one (null when it is not one). */
    private fun straightHighlight(stroke: InkStroke): InkStroke? {
        if (!straightHighlighter || stroke.brush != "Highlighter" || stroke.points.size < 3) return null
        val line = recognizeShape(pagePixels(stroke.points), dp(STRAIGHT_MIN_DP) / zoomValue)?.takeIf { it.size == 4 } ?: return null
        return highlighterLine(line, stroke.points.map { it.pressure }.average().toFloat())
    }
    /** The active highlighter along [line] (page pixels: x1, y1, x2, y2), points every few pixels so Ink draws it evenly, round ends. */
    private fun highlighterLine(line: FloatArray, pressure: Float): InkStroke {
        val steps = (hypot(line[2] - line[0], line[3] - line[1]) / dp(4f)).toInt().coerceIn(1, 400)
        val points = List(steps + 1) { i ->
            val f = i / steps.toFloat()
            InkPoint((line[0] + (line[2] - line[0]) * f) / width, (line[1] + (line[3] - line[1]) * f) / documentHeight, pressure, i * 4L)
        }
        return makeStroke(points)
    }
    private fun discardLiveStroke() {
        activePoints.clear(); ink.clearLive()
        if (Build.VERSION.SDK_INT >= 29) frontInk?.cancelActive()
    }
    /** Erases the ink a scribble crosses out; false when [stroke] is not a scribble over anything, so it is ink. */
    private fun scribbleOut(stroke: InkStroke): Boolean {
        if (!scribbleErases || stroke.brush !in SCRIBBLE_PENS) return false
        val scribble = pagePixels(stroke.points)
        if (!isScribble(scribble, dp(SCRIBBLE_MIN_DP) / zoomValue)) return false
        val tolerance = dp(6f) / zoomValue
        val box = stroke.bounds
        val crossed = strokeIndex.near(strokes, box.left, box.top, box.right, box.bottom, tolerance / minOf(width, documentHeight).coerceAtLeast(1))
            .filter { canErase(it) && crossesOut(scribble, pagePixels(it.points), tolerance) }.map { it.id }.toSet()
        // Text too, such as the lines Live Beautify makes from handwriting: a scribble over a line of it strikes it out.
        val crossedTexts = textContent.filter { text ->
            editable(text.layerId) && (!eraseActiveLayerOnly || text.layerId == activeLayerId) &&
                textPageBounds(text).let { box -> scribbleCoversBox(scribble, box.left, box.top, box.right, box.bottom, dp(6f) / zoomValue) }
        }.map { it.id }.toSet()
        if (crossed.isEmpty() && crossedTexts.isEmpty()) return false
        discardLiveStroke()
        strokes = strokes.filterNot { it.id in crossed }
        if (crossedTexts.isEmpty()) onStrokesChanged(strokes)
        else {
            // One change for ink and text together, so it is one undo step.
            textContent = textContent.filterNot { it.id in crossedTexts }; contentChanged()
            onGroupChanged(strokes, textContent, imageContent, blockContent)
        }
        onScribbleErased()
        return true
    }
    private fun commitSegment() {
        if (activePoints.isNotEmpty()) {
            val committed = makeStroke(activePoints.toList())
            if (scribbleOut(committed)) return
            straightHighlight(committed)?.let { straight ->
                discardLiveStroke()
                strokes = strokes + straight; onStrokesChanged(strokes)
                if (fingerStroke) rememberFingerStroke(straight)
                return
            }
            if (Build.VERSION.SDK_INT >= 29 && frontInk?.hasActive == true) frontInk?.finish(committed)
            else ink.finish(committed)
            activePoints.clear()
            strokes = strokes + committed; lastWritten = committed.id to android.os.SystemClock.uptimeMillis()
            val note = grownNote(committed)
            if (note == null) onStrokesChanged(strokes)
            else { blockContent = blockContent.map { if (it.id == note.id) note else it }; contentChanged(); onGroupChanged(strokes, textContent, imageContent, blockContent) }
            if (fingerStroke) rememberFingerStroke(committed)
        }
    }
    private fun rememberFingerStroke(stroke: InkStroke) {
        val now = android.os.SystemClock.uptimeMillis()
        while (recentFingerStrokes.isNotEmpty() && now - recentFingerStrokes.first().second > FingerDrawing.PALM_UNDO_MS) recentFingerStrokes.removeFirst()
        val small = (stroke.points.maxOf { it.x } - stroke.points.minOf { it.x }) * width < dp(FingerDrawing.PALM_MARK_DP) &&
            (stroke.points.maxOf { it.y } - stroke.points.minOf { it.y }) * documentHeight < dp(FingerDrawing.PALM_MARK_DP)
        if (small) recentFingerStrokes.addLast(stroke.id to now)
    }
    /** The pen landed: small finger strokes that ended just before it were the hand settling on the screen. */
    private fun dropPalmStrokes(penDownTime: Long) {
        val ids = recentFingerStrokes.filter { penDownTime - it.second in 0..FingerDrawing.PALM_UNDO_MS }.map { it.first }.toSet()
        recentFingerStrokes.clear()
        if (ids.isEmpty() || strokes.none { it.id in ids }) return
        strokes = strokes.filterNot { it.id in ids }; onStrokesChanged(strokes)
    }
    private fun barelyMoved(): Boolean {
        if (activePoints.isEmpty()) return true
        val slop = ViewConfiguration.get(context).scaledTouchSlop * 2f / zoomValue
        return (activePoints.maxOf { it.x } - activePoints.minOf { it.x }) * width < slop &&
            (activePoints.maxOf { it.y } - activePoints.minOf { it.y }) * documentHeight < slop
    }
    /** The tools in which a selection shows its handles. */
    private val connectMode get() = mode == CanvasMode.Lasso || mode == CanvasMode.MoveSelection || mode == CanvasMode.Shape || (mode == CanvasMode.Write && !brush.eraser)
    private fun finishGesture() {
        connect.cancel(); removeCallbacks(shapeHold); removeCallbacks(eraseHold)
        commitSegment(); commitShape(); finishLasso(); publishDrag(); publishObjects(); movingSelection = false
        activePointerId = MotionEvent.INVALID_POINTER_ID; lastEraserPoint = null; eraserCursor = null
        publishEdits(); resizingSelection = false; rotatingSelection = false; stretchAxis = 0; rulerSnapSide = 0; postInvalidateOnAnimation()
    }
    private fun publishDrag() { snapGuidesX = emptyList(); snapGuidesY = emptyList(); dragPlan = null
        val words = dragTexts; dragTexts = null
        if (dragBaseline != null) { dragBaseline = null; if (words != null && words !== textContent) onGroupChanged(strokes, textContent, imageContent, blockContent) else onStrokesChanged(strokes) } }
    private fun shapeStroke(): InkStroke? {
        val start = shapeStart ?: return null
        val end = shapeEnd ?: return null
        connect.joined(shapeKind, Offset(start.x * width, start.y * documentHeight), Offset(end.x * width, end.y * documentHeight)) {
            makeStroke(emptyList()).copy(color = inkAt(start, shapeColor), width = shapeWidth, lineStyle = shapeLineStyle.name.lowercase(), variant = "")
        }?.let { return it }
        val outline = ShapeGeometry.coded(shapeKind, start, end, width.toFloat(), documentHeight.toFloat(), unbounded = infiniteCanvas)
        // A border around its own light fill stays as picked.
        val lightFill = shapeFilled && shapeKind.closed && lightSurface(shapeFillColor)
        val border = if (lightFill) shapeColor else inkAt(start, shapeColor)
        return makeStroke(outline.map { (at, code) -> InkPoint(at.x, at.y, code) })
            .copy(engine = "shape-v1", brush = "Fineliner", width = shapeWidth,
                color = if (shapeBorderNone && shapeFilled && shapeKind.closed) border and 0xFFFFFF else border,
                lineStyle = shapeLineStyle.name.lowercase(), filled = shapeFilled && shapeKind.closed,
                fillColor = if (shapeFilled && shapeKind.closed) shapeFillColor else null)
    }
    /** The notebook's drawing scale (1:n, DrawingScale): a dimension line writes its real length beside itself. */
    var drawingScale: Int = 1

    /** The length label of a dimension line from [a] to [b], centred above its middle, or null when it is too short. */
    private fun dimensionLabel(a: Offset, b: Offset, colour: Int): InkText? {
        val pageHeight = documentHeight.toFloat().coerceAtLeast(1f); val pageWidth = width.toFloat().coerceAtLeast(1f)
        val dx = (b.x - a.x) * pageWidth; val dy = (b.y - a.y) * pageHeight
        if (kotlin.math.hypot(dx, dy) < dp(12f)) return null
        val mm = DrawingScale.millimetres(dx, dy, pageWidth, if (infiniteCanvas) pageWidth * 1.6f else pageHeight, drawingScale)
        val label = DrawingScale.label(mm, java.text.DecimalFormatSymbols.getInstance().decimalSeparator)
        val size = 11f
        val gap = size * .45f * pageWidth / 600f / pageHeight
        return InkText(text = label, x = (a.x + b.x) / 2f, y = minOf(a.y, b.y) + (kotlin.math.abs(b.y - a.y)) / 2f - gap, size = size,
            color = colour, layerId = activeLayerId, alignment = "Center")
    }

    /**
     * The number at the far end of a label line: one more than the highest number standing alone in a text on this page
     * (so 1, 2, 3 … as labels are added), set just past the end on the side the line points to.
     */
    private fun leaderLabel(a: Offset, b: Offset, colour: Int): InkText? {
        val pageHeight = documentHeight.toFloat().coerceAtLeast(1f); val pageWidth = width.toFloat().coerceAtLeast(1f)
        if (kotlin.math.hypot((b.x - a.x) * pageWidth, (b.y - a.y) * pageHeight) < dp(12f)) return null
        val next = (textContent.mapNotNull { it.text.trim().takeIf { t -> t.length in 1..3 && t.all(Char::isDigit) }?.toInt() }.maxOrNull() ?: 0) + 1
        val size = 12f
        val unit = size * pageWidth / 600f
        val right = b.x >= a.x
        return InkText(text = next.toString(), x = b.x + (if (right) unit * .35f else -unit * .35f) / pageWidth, y = b.y + unit * .35f / pageHeight,
            size = size, color = colour, layerId = activeLayerId, alignment = if (right) "Start" else "End")
    }

    private fun commitShape() {
        val start = shapeStart; val end = shapeEnd
        val stroke = shapeStroke()
        shapeStart = null; shapeEnd = null
        // A tap picks the shape under it; on bare paper it does nothing, instead of leaving a shape of no size.
        if (start != null && end != null && hypot((end.x - start.x) * width, (end.y - start.y) * documentHeight) < dp(6f) / zoomValue) {
            connect.hit(Offset(end.x * width, end.y * documentHeight))?.let { hit -> selectedStrokeIds = setOf(hit.id); onSelectionChanged(selectedStrokeIds) }
            return
        }
        if (stroke != null && shapeKind in setOf(ShapeKind.Dimension, ShapeKind.Leader) && start != null && end != null) {
            (if (shapeKind == ShapeKind.Dimension) dimensionLabel(start, end, stroke.color) else leaderLabel(start, end, stroke.color))?.let { label ->
                strokes = strokes + stroke; textContent = textContent + label; contentChanged()
                onBlocksChanged(blockContent, strokes, textContent, images)
                selectedStrokeIds = setOf(stroke.id); onSelectionChanged(selectedStrokeIds)
                return
            }
        }
        if (stroke != null) {
            strokes = strokes + stroke; onStrokesChanged(strokes)
            // Select the new shape so its handles (resize, rotate) and the mirror/rotate bar show at once.
            selectedStrokeIds = setOf(stroke.id); onSelectionChanged(selectedStrokeIds)
        }
    }
    private fun canErase(stroke: InkStroke) = editable(stroke.layerId) && (!eraseActiveLayerOnly || stroke.layerId == activeLayerId)
    private fun lassoPolygon(): List<Offset> {
        if (lassoKind != LassoKind.Rectangle || lasso.size < 2 || (gestureMode == CanvasMode.Write && activeBrush.eraser)) return lasso
        val a = lasso.first(); val b = lasso.last()
        return listOf(a, Offset(b.x, a.y), b, Offset(a.x, b.y))
    }
    private fun finishLasso() {
        val polygon = lassoPolygon()
        val erase = gestureMode == CanvasMode.Write && activeBrush.eraser && eraserMode == EraserMode.Lasso
        // A tap or a tiny loop with the lasso picks the object under it.
        val tiny = lasso.isNotEmpty() && (lasso.maxOf { it.x } - lasso.minOf { it.x }) * width < dp(12f) &&
            (lasso.maxOf { it.y } - lasso.minOf { it.y }) * documentHeight < dp(12f)
        if (!erase && gestureMode == CanvasMode.Lasso && tiny && picks == null) {
            val tap = lasso.first()
            val picked = if (selectObjectIn(emptyList(), tap)) emptyList() else connect.pick(Offset(tap.x * width, tap.y * documentHeight), polygon)
            lasso.clear()
            if (picked.isNotEmpty()) { selectedStrokeIds = picked.map { it.id }.toSet(); onSelectionChanged(selectedStrokeIds) }
            return
        }
        if (!erase && picks != null) { picks?.let { circle(it, polygon, tiny) }; lasso.clear(); return }
        if (polygon.size >= 3) {
            val found = strokeIndex.near(strokes, polygon.minOf { it.x }, polygon.minOf { it.y }, polygon.maxOf { it.x }, polygon.maxOf { it.y }, .00001f)
                .filter { (if (erase) canErase(it) else editable(it.layerId)) && InkGeometry.intersects(it, polygon) }
            // What the loop was drawn inside of (a filled box, a picture) is taken only when nothing else is in the loop, and
            // of the rest what lies mostly inside it.
            val exact = !erase && gestureMode == CanvasMode.Lasso && lassoKind == LassoKind.Freeform
            val within = if (exact) takeExactly(found, polygon) else InkGeometry.lassoed(found.filterNot { InkGeometry.surrounds(it, polygon) }, polygon)
            // Several items of any kind are one selection; a single object or only ink keeps its own selection.
            val objects = if (!erase && gestureMode == CanvasMode.Lasso) objectsInLasso(polygon, besides = within.isNotEmpty()) else null
            val ids = when {
                // Around an object, a stroke that only passes through the loop (the box it stands in) is not meant either.
                objects != null && objects.count > 0 -> within.filter { InkGeometry.mostlyInside(it, polygon) }
                within.isEmpty() -> if (exact) emptyList() else found
                else -> within
            }.map { it.id }.toSet()
            if (objects != null && objects.count > 0 && ids.size + objects.count >= 2) { selectGroup(objects.copy(strokes = ids)); lasso.clear(); return }
            if (erase && ids.isNotEmpty()) {
                if (editBaseline == null) editBaseline = strokes
                strokes = strokes.filterNot { it.id in ids }
            } else if (!erase && ids.isEmpty() && gestureMode == CanvasMode.Lasso) selectObjectIn(polygon, null)
            else if (!erase) { selectedStrokeIds = ids; onSelectionChanged(ids) }
        }
        lasso.clear()
    }
    /** Keeps the loop [polygon] with what it holds; a tap in a loop takes it back. */
    private fun circle(picks: CirclePicks, polygon: List<Offset>, tap: Boolean) {
        if (picks.owner !== this) { picks.owner?.postInvalidateOnAnimation(); picks.owner = this; picks.loops = emptyList() }
        if (tap) { picks.loops.lastOrNull { loop -> polygon.firstOrNull()?.let { InkGeometry.contains(it, loop.around) } == true }?.let { picks.loops -= it }; postInvalidateOnAnimation(); return }
        if (polygon.size < 3) return
        val near = strokeIndex.near(strokes, polygon.minOf { it.x }, polygon.minOf { it.y }, polygon.maxOf { it.x }, polygon.maxOf { it.y }, .00001f).filter { editable(it.layerId) && InkGeometry.mostlyInside(it, polygon) }
        val objects = objectsInLasso(polygon, besides = true)
        val covers = blockContent.filter { it.kind == InkBlock.Cover }.map { it.id }.toSet()
        val held = objects.copy(strokes = near.map { it.id }.toSet(), blocks = objects.blocks - covers)
        if (held.count > 0) picks.loops += CirclePicks.Loop(polygon.toList(), held)
        postInvalidateOnAnimation()
    }
    /** The free lasso takes just what is in the loop: ink that crosses its line is cut there, and the rest stays. */
    private fun takeExactly(found: List<InkStroke>, polygon: List<Offset>): List<InkStroke> {
        val taken = mutableListOf<InkStroke>()
        val parted = java.util.IdentityHashMap<InkStroke, List<InkStroke>>()
        for (stroke in found) {
            if (!InkGeometry.cuttable(stroke)) { if (!InkGeometry.surrounds(stroke, polygon) && InkGeometry.mostlyInside(stroke, polygon)) taken += stroke; continue }
            val (inside, outside) = InkGeometry.cut(stroke, polygon)
            taken += inside
            if (inside.isNotEmpty() && outside.isNotEmpty()) parted[stroke] = outside + inside
        }
        if (parted.isNotEmpty()) {
            onStrokesCut(parted.values.flatten().map { it.id })
            strokes = strokes.flatMap { parted[it] ?: listOf(it) }
            onStrokesChanged(strokes)
        }
        return taken
    }
    private fun publishEdits() {
        val previous = editBaseline
        val erased = eraseGesture
        editBaseline = null; eraseGesture = false
        if (previous != null && previous != strokes) onStrokesChanged(strokes)
        if (erased) onEraseFinished()
    }
    /** The standard transform frame: corners scale, side bars stretch, the top knob rotates, the bar below mirrors and turns. */
    private fun drawTransformBox(canvas: Canvas, b: RectF) {
        // While an arrow is drawn out of the shape only the arrow and what it would hold show.
        if (connect.dragging) { connect.drawDrag(canvas); return }
        if (connect.connector() == null) drawTransformFrame(canvas, b, sides = true)
        if (dragBaseline == null && connectMode && !studying) connect.drawHandles(canvas)
        val actions = strokeActions
        drawActionBar(canvas, selectionActionRects(b, actions.size, strokeBarGap), actions)
    }
    private fun drawTransformFrame(canvas: Canvas, b: RectF, sides: Boolean, rotate: Boolean = true) {
        val d = resources.displayMetrics.density / zoomValue
        canvas.drawRect(b, selectionPaint)
        transformFrame.strokeWidth = 1.5f * d
        // Rotation knob with a turning arrow.
        if (rotate) {
        val knob = rotateKnob(b); val knobR = 12f * d
        if (knob.x == b.centerX()) canvas.drawLine(b.centerX(), b.top, b.centerX(), knob.y + knobR, transformFrame)
        canvas.drawCircle(knob.x, knob.y, knobR, transformFill); canvas.drawCircle(knob.x, knob.y, knobR, transformFrame)
        canvas.save(); canvas.translate(knob.x - 8f * d, knob.y - 8f * d); canvas.scale(16f * d / 24f, 16f * d / 24f)
        actionIconPaint.color = FolioColors.Selection.toArgb(); canvas.drawPath(rotateGlyph, actionIconPaint); canvas.restore()
        }
        // Side bars: drag to change only the width or only the height.
        if (sides) drawSideBars(canvas, b, d)
        // Corner squares: scale keeping the proportions.
        val c = 6f * d
        listOf(Offset(b.left, b.top), Offset(b.right, b.top), Offset(b.right, b.bottom), Offset(b.left, b.bottom)).forEach {
            canvas.drawRect(it.x - c, it.y - c, it.x + c, it.y + c, transformFill); canvas.drawRect(it.x - c, it.y - c, it.x + c, it.y + c, transformFrame)
        }
    }
    /** The turning knob: above the frame, or off its top right corner on a shape, whose top side has an arrow button. */
    private fun rotateKnob(b: RectF): Offset {
        val d = resources.displayMetrics.density / zoomValue
        return if (connect.shape() != null) Offset(b.right + 30f * d, b.top - 30f * d) else Offset(b.centerX(), b.top - ROTATE_HANDLE_DP * d)
    }
    /** Room below the frame before the action bar: a shape's lower arrow button goes there. */
    private val strokeBarGap get() = if (connect.shape() != null) ConnectTool.BUTTON_AWAY + 20f else 16f
    private fun drawSideBars(canvas: Canvas, b: RectF, d: Float) {
        val barLong = 18f * d; val barShort = 6f * d
        listOf(Offset(b.centerX(), b.top), Offset(b.centerX(), b.bottom)).forEach {
            val r = RectF(it.x - barLong / 2, it.y - barShort / 2, it.x + barLong / 2, it.y + barShort / 2)
            canvas.drawRoundRect(r, barShort / 2, barShort / 2, transformFill); canvas.drawRoundRect(r, barShort / 2, barShort / 2, transformFrame)
        }
        listOf(Offset(b.left, b.centerY()), Offset(b.right, b.centerY())).forEach {
            val r = RectF(it.x - barShort / 2, it.y - barLong / 2, it.x + barShort / 2, it.y + barLong / 2)
            canvas.drawRoundRect(r, barShort / 2, barShort / 2, transformFill); canvas.drawRoundRect(r, barShort / 2, barShort / 2, transformFrame)
        }
    }
    private fun drawActionBar(canvas: Canvas, buttons: List<RectF>, actions: List<CanvasAction>) {
        val d = resources.displayMetrics.density / zoomValue
        val bar = RectF(buttons.first().left - 4f * d, buttons.first().top - 4f * d, buttons.last().right + 4f * d, buttons.last().bottom + 4f * d)
        actionBarBorder.strokeWidth = 1f * d; actionBarBorder.color = FolioColors.Line.toArgb(); actionBarFill.color = FolioColors.Surface.toArgb()
        canvas.drawRoundRect(bar, 12f * d, 12f * d, actionBarFill); canvas.drawRoundRect(bar, 12f * d, 12f * d, actionBarBorder)
        actionIconPaint.color = FolioColors.Ink.toArgb()
        buttons.forEachIndexed { i, r ->
            val icon = minOf(22f * d, r.width() * .7f)
            // Delete is separated by a hairline and drawn in red.
            if (actions[i] == CanvasAction.Delete) {
                canvas.drawLine(r.left - 1f * d, r.top + 8f * d, r.left - 1f * d, r.bottom - 8f * d, actionBarBorder)
                actionIconPaint.color = FolioColors.Danger.toArgb()
            }
            canvas.save(); canvas.translate(r.centerX() - icon / 2, r.centerY() - icon / 2); canvas.scale(icon / 24f, icon / 24f)
            canvas.drawPath(actionPaths.getValue(actions[i]), actionIconPaint); canvas.restore()
            actionIconPaint.color = FolioColors.Ink.toArgb()
        }
        actionIconPaint.color = FolioColors.Ink.toArgb()
    }
    private fun selectionActionRects(b: RectF, count: Int, below: Float = 16f): List<RectF> {
        val d = resources.displayMetrics.density / zoomValue
        val gap = 2f * d
        // A long bar shrinks and shifts to stay inside what is on screen (narrow phones, selections near an edge).
        val visibleLeft = -panX / zoomValue + 6f * d
        val visibleRight = (width - panX) / zoomValue - 6f * d
        val size = minOf(36f * d, (visibleRight - visibleLeft - (count - 1) * gap) / count).coerceAtLeast(24f * d)
        val total = count * size + (count - 1) * gap
        var top = b.bottom + below * d
        // Near the bottom of a page, show the bar above the rotation knob instead.
        if (!infiniteCanvas && top + size > documentHeight) top = (b.top - ROTATE_HANDLE_DP * d - 24f * d - size).coerceAtLeast(0f)
        val left = (b.centerX() - total / 2).coerceIn(visibleLeft, maxOf(visibleLeft, visibleRight - total))
        return (0 until count).map { RectF(left + it * (size + gap), top, left + it * (size + gap) + size, top + size) }
    }
    private fun applySelectionAction(action: CanvasAction) {
        if (action.handledByEditor) { onCanvasAction(action); return }
        val ids = strokes.filter { it.id in selectedStrokeIds && editable(it.layerId) }.map { it.id }.toSet()
        if (ids.isEmpty()) return
        if (action == CanvasAction.Delete) {
            // A connector's words go with it.
            val words = connect.connector()?.let { links(emptySet()).labelsOf(it) }.orEmpty().map { it.id }
            strokes = strokes.filterNot { it.id in ids }
            selectedStrokeIds = emptySet(); onSelectionChanged(emptySet())
            if (words.isNotEmpty()) { textContent = textContent.filterNot { it.id in words }; contentChanged(); onGroupChanged(strokes, textContent, imageContent, blockContent) }
            else onStrokesChanged(strokes)
            postInvalidateOnAnimation(); return
        }
        val linked = links(ids, plain = true); val before = texts
        val turned = when (action) {
            CanvasAction.MirrorX -> InkSelection.transform(strokes, ids, flipX = true, unbounded = infiniteCanvas, fixedWidth = endlessPage)
            CanvasAction.MirrorY -> InkSelection.transform(strokes, ids, flipY = true, unbounded = infiniteCanvas, fixedWidth = endlessPage)
            CanvasAction.RotateLeft -> InkSelection.transform(strokes, ids, rotation = -90f, unbounded = infiniteCanvas, fixedWidth = endlessPage)
            else -> InkSelection.transform(strokes, ids, rotation = 90f, unbounded = infiniteCanvas, fixedWidth = endlessPage)
        }
        val (followed, words) = linked.follow(turned)
        changePage(followed, words, selectedStrokeIds)
        if (words !== before) onGroupChanged(strokes, textContent, imageContent, blockContent) else onStrokesChanged(strokes)
    }
    private fun selectionBounds(): RectF? {
        if (selectedStrokeIds.isEmpty()) return null
        val boxes = strokes.filter { it.id in selectedStrokeIds && it.points.isNotEmpty() && layers.any { l -> l.id == it.layerId && l.visible } }.map { it.bounds }
        if (boxes.isEmpty()) return null
        return RectF(boxes.minOf { it.left } * width - 8, boxes.minOf { it.top } * documentHeight - 8, boxes.maxOf { it.right } * width + 8, boxes.maxOf { it.bottom } * documentHeight + 8)
    }
}

/** The grey around a page that is smaller than the canvas (landscape, zoomed out). */
/** The desk around a page follows the theme ([FolioColors.Desk]); read at draw time. */
internal val PAGE_DESK_COLOR: Int get() = FolioColors.Desk.toArgb()
/** How much of the view may be left under a page that is still shown as filling it. */
private const val SNUG_ROOM = .06f
internal const val MIN_INFINITE_ZOOM = .01f
