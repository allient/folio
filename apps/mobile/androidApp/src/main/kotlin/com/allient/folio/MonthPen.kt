package com.allient.folio

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.abs

/** What the person writes with in the calendar: one pen, eraser and Undo for the days of the month and the page of the chosen one. */
internal class CalendarPen(preferences: SharedPreferences, private val chosen: androidx.compose.runtime.MutableState<String>) {
    val pens: List<BrushStyle> = BrushPresetStore(preferences).load().let { it.presets.ifEmpty { it.options.take(1) } }
    var penId by chosen
    val pen get() = pens.firstOrNull { it.presetId == penId } ?: pens.first()
    var erasing by mutableStateOf(false)
    /** How to take back each change made here, with the day whose page it was made on (0: the month itself). */
    private val steps = mutableStateListOf<Pair<Int, () -> Unit>>()

    fun step(day: Int, back: () -> Unit) { steps += day to back; if (steps.size > 100) steps.removeAt(0) }
    /** Only what is in sight is taken back: the month and the page of [day]. */
    fun canUndo(day: Int) = steps.any { it.first == 0 || it.first == day }
    fun undo(day: Int) { val at = steps.indexOfLast { it.first == 0 || it.first == day }; if (at >= 0) steps.removeAt(at).second() }
}

@Composable
internal fun rememberCalendarPen(): CalendarPen {
    val context = LocalContext.current
    val chosen = rememberSaveable { mutableStateOf("") }
    return remember { CalendarPen(context.getSharedPreferences("editor", Context.MODE_PRIVATE), chosen) }
}

/**
 * The month's squares for the pen, over the calendar's own drawing of them. The pen writes; a finger chooses a day or
 * turns the month, and so does a dot of the pen, which nobody writes alone.
 */
@Composable
internal fun MonthPen(repository: NotebookViewModel, squares: MonthSquares, firstWeekday: Int, day: Int, hand: CalendarPen, modifier: Modifier, title: (Int) -> String, onDay: (Int) -> Unit, onTurn: (Int) -> Unit) =
    // Other squares are another view: a stroke under way when the month turns ends on the month it was begun on.
    key(squares) { SquaresPen(repository, squares, firstWeekday, day, hand, modifier, title, onDay, onTurn) }

@Composable
private fun SquaresPen(repository: NotebookViewModel, squares: MonthSquares, firstWeekday: Int, day: Int, hand: CalendarPen, modifier: Modifier, title: (Int) -> String, onDay: (Int) -> Unit, onTurn: (Int) -> Unit) {
    val context = LocalContext.current
    val settings = remember { MemoInput(context.getSharedPreferences("editor", Context.MODE_PRIVATE)) }
    // What the view was given last: a stroke that ends is compared with that, not with what came from elsewhere meanwhile.
    val given = remember { arrayOf(emptyList<MonthStroke>()) }
    val shown = remember(repository.notebooks.filter { it.calendar > 0 }, squares) { MonthInk.read(repository.notebooks, squares, given[0]) }
    val chooseDay by rememberUpdatedState(onDay); val turn by rememberUpdatedState(onTurn)
    var canvas by remember { mutableStateOf<MonthInkView?>(null) }

    fun write(after: List<InkStroke>) {
        val before = given[0]; val notes = repository.notebooks
        val known = before.mapTo(HashSet()) { it.kept.id }
        val dot = after.singleOrNull { it.id !in known }?.takeIf { after.size == before.size + 1 && canvas?.isDot(it) == true }
        if (dot != null) {
            canvas?.ink?.strokes = before.map { it.shown }
            dot.points.first().let { chooseDay(MonthInk.dayAt(squares, it.x, it.y)) }
            return
        }
        canvas?.wrote()
        val (next, now) = MonthInk.write(notes, squares, before, after, firstWeekday, title)
        // Nothing of it could be changed, as ink on a locked layer: it shows again.
        if (next === notes) { canvas?.ink?.strokes = now.map { it.shown }; return }
        given[0] = now
        // A stroke that went on as another one: the canvas has both at once, or the next stroke would take the second for erased.
        if (now.size != after.size) canvas?.ink?.strokes = now.map { it.shown }
        fun pages(all: List<Notebook>) = all.filter { it.calendar > 0 }.flatMap { it.pages }.associateBy { it.id }
        val had = pages(notes)
        val changed = pages(next).filter { (id, page) -> page !== had[id] }
        // Undo takes back only this change, and leaves a page that was made for it, blank.
        hand.step(0) { repository.saveNotes(changed.entries.fold(repository.notebooks) { all, (id, page) -> MonthInk.put(all, id) { MonthInk.back(it, had[id]?.strokes.orEmpty(), page.strokes) } }) }
        repository.saveNotes(next)
    }

    AndroidView(factory = { MonthInkView(it).also { view -> settings.apply(view.ink); view.ink.template = CLEAR_PAPER; canvas = view } }, update = { view ->
        view.onDay = { x, y -> chooseDay(MonthInk.dayAt(squares, x, y)) }; view.onTurn = { turn(it) }
        view.ink.brush = if (hand.erasing) brushes.last() else hand.pen
        // The pen's black is light where the calendar is dark; what is kept is black.
        view.ink.paperColor = if (squares.dark) "dark" else ""
        view.ink.onStrokesChanged = ::write
        view.ink.onPenButton = { when (it) { PenClickAction.SwitchEraser, PenClickAction.PreviousTool -> { view.ink.flushInput(); hand.erasing = !hand.erasing }; PenClickAction.Undo -> { view.ink.flushInput(); hand.undo(day) }; else -> Unit } }
        if (!view.ink.hasPendingEdits && !view.ink.writing) { given[0] = shown; view.ink.strokes = shown.map { it.shown } }
    }, modifier = modifier.testTag("calendar-month-pen"))
    // A stroke under way when the month is left is kept.
    DisposableEffect(Unit) { onDispose { canvas?.ink?.flushInput() } }
}

/** The ink over the month. Everything reaches the ink, so a pen that lands beside a resting hand writes; what a finger does alone is read here. */
internal class MonthInkView(context: Context) : FrameLayout(context) {
    val ink = InkCanvasView(context) {}.also { it.fingerDrawing = false; it.pinchToZoomEnabled = false; it.setBackgroundColor(Color.TRANSPARENT) }
    /** A tap, in fractions of the view. */
    var onDay: (Float, Float) -> Unit = { _, _ -> }
    var onTurn: (Int) -> Unit = {}
    private val pen = PenProximity()
    private val density = resources.displayMetrics.density
    private var finger = false
    private var startX = 0f
    private var startY = 0f
    private var lastInk = Long.MIN_VALUE / 2
    private var penDown = 0L
    private var beforePen = Long.MIN_VALUE / 2

    init {
        addView(ink, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        // The days under it are what a screen reader reads.
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

    /** A short touch of the pen that is not part of writing: over the i, a dot follows other strokes. */
    fun isDot(stroke: InkStroke): Boolean {
        val box = stroke.bounds
        return (box.right - box.left) * width < 5 * density && (box.bottom - box.top) * height < 5 * density &&
            (stroke.points.lastOrNull()?.elapsedMillis ?: 0) < 300 && penDown - beforePen > DOT_ALONE_MS
    }
    fun wrote() { lastInk = penDown }

    private fun isPen(event: MotionEvent) = (0 until event.pointerCount).any { event.getToolType(it).let { type -> type == MotionEvent.TOOL_TYPE_STYLUS || type == MotionEvent.TOOL_TYPE_ERASER } }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val withPen = isPen(event)
        if (withPen) {
            pen.touched(event.eventTime); finger = false
            if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) { beforePen = lastInk; penDown = event.eventTime }
        } else when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { finger = !pen.near(event.eventTime); startX = event.x; startY = event.y }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> finger = false
            MotionEvent.ACTION_UP -> if (finger) {
                finger = false
                val dx = event.x - startX; val dy = event.y - startY; val slop = ViewConfiguration.get(context).scaledTouchSlop
                if (abs(dx) <= slop && abs(dy) <= slop) { if (event.eventTime - event.downTime < 500 && width > 0 && height > 0) onDay(event.x / width, event.y / height) }
                else if (abs(dx) > 56 * density && abs(dx) > abs(dy)) onTurn(if (dx > 0) -1 else 1)
            }
        }
        super.dispatchTouchEvent(event)
        return true
    }

    override fun dispatchHoverEvent(event: MotionEvent): Boolean { if (isPen(event)) pen.hovered(event.eventTime); return super.dispatchHoverEvent(event) }

    private companion object { const val DOT_ALONE_MS = 1_200L }
}
