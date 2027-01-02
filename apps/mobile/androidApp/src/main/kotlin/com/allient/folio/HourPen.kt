package com.allient.folio

import android.content.Context
import android.view.Gravity
import android.view.MotionEvent
import android.widget.FrameLayout
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.motionEventSpy
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.allient.folio.home.HandWritten
import com.google.mlkit.common.MlKitException
import kotlinx.coroutines.CancellationException
import kotlin.math.roundToInt

/**
 * The hours of some days for the pen. [content] puts the ink between the grounds of what stands there and their names, so
 * both are read. The pen writes wherever it lands; a dot of it is the tap of a finger, and a finger does what it always
 * did: it scrolls, taps and drags.
 */
@Composable
internal fun HourPen(notes: List<Notebook>, now: () -> List<Notebook>, onSave: (List<Notebook>) -> Unit, squares: HourSquares, hour: Dp, day: Int, hand: CalendarPen, modifier: Modifier, title: (Int) -> String, onTap: (x: Float, minute: Int) -> Unit, content: @Composable (ink: @Composable () -> Unit, marks: HourMarks) -> Unit) =
    key(squares) { SquaresPen(notes, now, onSave, squares, hour, day, hand, modifier, title, onTap, content) }

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun SquaresPen(notes: List<Notebook>, now: () -> List<Notebook>, onSave: (List<Notebook>) -> Unit, squares: HourSquares, hour: Dp, day: Int, hand: CalendarPen, modifier: Modifier, title: (Int) -> String, onTap: (Float, Int) -> Unit, content: @Composable (@Composable () -> Unit, HourMarks) -> Unit) {
    val context = LocalContext.current
    val settings = remember { MemoInput(context.getSharedPreferences("editor", Context.MODE_PRIVATE)) }
    val given = remember { arrayOf(emptyList<HourStroke>()) }
    val shown = remember(notes.filter { it.calendar > 0 }, squares) { HourInk.read(notes, squares, given[0]) }
    val tap by rememberUpdatedState(onTap)
    val across = with(LocalDensity.current) { (hour.toPx() * squares.across).roundToInt() }
    val view = remember { HourInkView(context).also { settings.apply(it.ink); it.ink.template = CLEAR_PAPER } }
    fun write(after: List<InkStroke>) {
        val before = given[0]; val had = now()
        val known = before.mapTo(HashSet()) { it.kept.id }
        val dot = after.singleOrNull { it.id !in known }?.takeIf { after.size == before.size + 1 && view.isDot(it) }
        if (dot != null) {
            view.ink.strokes = before.map { it.shown }
            dot.points.first().let { tap(it.x * squares.across / (squares.count * squares.wide), squares.at(it.x, it.y).second) }
            return
        }
        view.wrote()
        val (next, drawn) = HourInk.write(had, squares, before, after, title)
        // Nothing of it could be changed, as ink on a locked layer: it shows again.
        if (next === had) { view.ink.strokes = drawn.map { it.shown }; return }
        given[0] = drawn
        // What is drawn is what is kept: a line cut at the edge, or one that went on as another.
        val same = drawn.size == after.size && drawn.indices.all { drawn[it].shown === after[it] }
        if (!same) view.ink.strokes = drawn.map { it.shown }
        val was = before.associateBy { it.kept.id }; val are = drawn.associateBy { it.kept.id }
        val days = (was.keys + are.keys).filter { was[it]?.kept !== are[it]?.kept }.map { (are[it] ?: was.getValue(it)).day }
        hand.save(now, onSave, next, CalendarPen.Place.Hours, days)
    }
    // The spy hears touches where they are on the screen of Compose; the hours scroll under them.
    val place = remember { arrayOfNulls<LayoutCoordinates>(1) }
    Box(modifier.onPlaced { place[0] = it }.motionEventSpy { event ->
        place[0]?.takeIf { it.isAttached }?.positionInRoot()?.let { at -> event.offsetLocation(-at.x, -at.y); try { view.hears(event) } finally { event.offsetLocation(at.x, at.y) } }
    }.pointerInput(Unit) {
        awaitPointerEventScope {
            // Whole gestures: one the pen is in, or a hand beside it, is not for what lies under.
            var ours = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.any { it.type == PointerType.Stylus || it.type == PointerType.Eraser } || view.handBesidePen) ours = true
                if (ours) event.changes.forEach { it.consume() }
                if (event.changes.none { it.pressed }) { if (ours) view.over(); ours = false }
            }
        }
    }.testTag("calendar-hours-pen")) {
        content({
            AndroidView(factory = { view }, update = {
                view.size(across, (across * WeekSheet.ASPECT).roundToInt())
                // As fine as on a page that fills the screen: this surface is wider than what is seen of it.
                val fine = (context.resources.displayMetrics.let { minOf(it.widthPixels, it.heightPixels) } / across.toFloat()).coerceAtMost(1f)
                view.ink.brush = if (hand.erasing) brushes.last() else hand.pen.let { it.copy(width = it.width * fine) }
                view.ink.paperColor = if (squares.dark) "dark" else ""
                view.ink.onStrokesChanged = ::write
                view.ink.onPenButton = { when (it) { PenClickAction.SwitchEraser, PenClickAction.PreviousTool -> { view.ink.flushInput(); hand.erasing = !hand.erasing }; PenClickAction.Undo -> { view.ink.flushInput(); hand.undo(day) }; else -> Unit } }
                if (!view.ink.hasPendingEdits && !view.ink.writing) { given[0] = shown; view.ink.strokes = shown.map { it.shown } }
            }, modifier = Modifier.fillMaxSize().clipToBounds())
        }, remember(shown) { HourMarks(shown) })
    }
    DisposableEffect(Unit) { hand.sees(CalendarPen.Place.Hours, squares.start until squares.start + squares.count, page = squares.count == 1); onDispose { view.ink.flushInput() } }
}

/** The ink over the hours. It is given every touch by [hears], and takes none itself: what lies over it gets those of a finger. */
internal class HourInkView(context: Context) : MonthInkView(context) {
    private var down = false
    /** The gesture under way is that of a hand lying beside the pen. */
    var handBesidePen = false; private set

    fun size(width: Int, height: Int) { val now = ink.layoutParams; if (now.width != width || now.height != height) ink.layoutParams = LayoutParams(width, height, Gravity.TOP or Gravity.START) }

    fun hears(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE, MotionEvent.ACTION_HOVER_EXIT -> { hovered(event); return }
            MotionEvent.ACTION_DOWN -> { down = true; handBesidePen = !isPen(event) && pen.near(event.eventTime) }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> down = false
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> Unit
            else -> return
        }
        super.dispatchTouchEvent(event)
    }

    /** The gesture ended. When the system took it away nothing said so to the ink. */
    fun over() {
        if (down) { down = false; val now = android.os.SystemClock.uptimeMillis(); MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0).let { super.dispatchTouchEvent(it); it.recycle() } }
        handBesidePen = false
    }

    override fun dispatchTouchEvent(event: MotionEvent) = false
}

/** The pen, the eraser and Undo, for a view with no page of a day beside it. They come with the first thing [written] there: before that there is nothing to rub out or take back. */
@Composable
internal fun PenTools(hand: CalendarPen, day: Int, written: Boolean) = Row(verticalAlignment = Alignment.CenterVertically) {
    if (hand.canUndo(day)) InkToolButton(InkIcon.Undo, stringResource(R.string.editor_undo), { hand.undo(day) }, buttonSize = 48.dp, tint = ChromeInk, tag = "hours-undo")
    if (written || hand.erasing) {
        val pen = hand.pen
        StandingPen(pen.name, Color(pen.color), !hand.erasing, modifier = Modifier.testTag("hours-pen").clickable(interactionSource = null, indication = null, role = Role.Button) { hand.erasing = false }
            .semantics { contentDescription = pen.label; selected = !hand.erasing }, first = true, last = true)
        BarEraser(hand.erasing, "hours-eraser") { hand.erasing = !hand.erasing }
    }
}

/** What is written by hand at an hour, to be read as the name of an event, or null where nothing is. */
internal fun writtenAt(context: Context, notebooks: List<Notebook>, day: Int, minute: Int): HandWritten? {
    // A mark of the pen beside an event is no name of one.
    val strokes = HourInk.near(notebooks, day, minute).filter { it.brush != "Highlighter" }
    if (strokes.isEmpty()) return null
    return HandWritten(HourInk.begins(strokes)) { download ->
        val language = HandwritingRecognizer.language(context)
        try {
            if (!download && !HandwritingRecognizer.isDownloaded(language)) null else HandwritingRecognizer.recognizeLines(strokes, language).firstOrNull().orEmpty().replace('\n', ' ')
        } catch (error: CancellationException) { throw error }
        catch (error: Exception) { if (error !is MlKitException) AppAnalytics.recordFailure(error, "calendar_handwriting"); null }
    }
}
