package com.allient.folio

import android.content.Context
import android.content.SharedPreferences
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

/** The page of [day] as it is now: its notebook's id and the page, or null while nothing is written. */
internal fun ownPage(notebooks: List<Notebook>, day: Int): Pair<Notebook, NotebookPage>? {
    val own = CalendarNotes.pages(notebooks.filter { note -> note.calendar > 0 })[day]?.firstOrNull { it.own } ?: return null
    val note = notebooks.first { it.id == own.notebookId }
    return note to note.pages.first { it.id == own.pageId }
}

/** The notes with [change] made to the page of [day]. A day gets its page with the first thing written, never by being looked at. */
internal fun withMemo(notebooks: List<Notebook>, day: Int, blank: NotebookPage, title: (Int) -> String, change: (NotebookPage) -> NotebookPage): List<Notebook> {
    val (note, page) = ownPage(notebooks, day) ?: return change(blank).let { if (it == blank) notebooks else CalendarNotes.openDay(notebooks, day, title, it).first }
    val changed = change(page)
    if (changed == page) return notebooks
    return notebooks.map { if (it.id == note.id) it.copy(updatedAt = System.currentTimeMillis(), pages = it.pages.map { old -> if (old.id == page.id) changed else old }) else it }
}

/**
 * The day's page to write on in the calendar itself: the page that opens with [onOpen], seen from its top, with the first
 * pen of the bar, the eraser and undo. The notebook has everything else. A finger that does not write scrolls it.
 */
@Composable
internal fun DayMemo(repository: NotebookViewModel, day: Int, modifier: Modifier, title: (Int) -> String, onOpen: (notebookId: String, pageId: String) -> Unit) = key(day) {
    val context = LocalContext.current
    val preferences = remember { context.getSharedPreferences("editor", Context.MODE_PRIVATE) }
    val pen = remember { BrushPresetStore(preferences).load().let { it.presets.firstOrNull() ?: it.options.first() } }
    val settings = remember { MemoInput(preferences) }
    var fingers by remember { mutableStateOf(FingerDrawing.read(preferences)) }
    var erasing by remember { mutableStateOf(false) }
    var canvas by remember { mutableStateOf<InkCanvasView?>(null) }
    // The strokes before each change made here, for Undo.
    val steps = remember { mutableStateListOf<List<InkStroke>>() }
    val blank = remember { NotebookPage() }
    val page = ownPage(repository.notebooks, day)?.second ?: blank
    val shape = remember { FullPageShape.read(preferences, context)?.first ?: context.displayPortraitAspect() }

    fun save(change: (NotebookPage) -> NotebookPage) {
        val notes = repository.notebooks
        val next = withMemo(notes, day, blank, title, change)
        if (next !== notes) repository.saveNotes(next)
    }
    fun write(strokes: List<InkStroke>) = save { now ->
        if (now.strokes == strokes) now else { steps += now.strokes; if (steps.size > 50) steps.removeAt(0); now.copy(strokes = strokes) }
    }
    fun undo() { canvas?.flushInput(); steps.removeLastOrNull()?.let { before -> save { it.copy(strokes = before) } } }

    val round = RoundedCornerShape(20.dp)
    Column(modifier.clip(round).background(FolioColors.Surface).border(1.dp, FolioColors.Hairline, round).testTag("calendar-memo")) {
        Row(Modifier.fillMaxWidth().height(52.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.calendar_memo), Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = FolioColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            InkToolButton(InkIcon.Pen, stringResource(R.string.calendar_memo_pen), { erasing = false }, selected = !erasing, buttonSize = 48.dp, tag = "memo-pen")
            InkToolButton(InkIcon.Eraser, stringResource(R.string.editor_eraser), { erasing = !erasing }, selected = erasing, buttonSize = 48.dp, tag = "memo-eraser")
            InkToolButton(InkIcon.Undo, stringResource(R.string.editor_undo), ::undo, enabled = steps.isNotEmpty(), buttonSize = 48.dp, tint = if (steps.isEmpty()) FolioColors.Muted.copy(alpha = .5f) else ChromeInk, tag = "memo-undo")
            InkToolButton(InkIcon.Expand, stringResource(R.string.calendar_memo_open), {
                canvas?.flushInput()
                val (notes, noteId, pageId) = CalendarNotes.openDay(repository.notebooks, day, title, blank)
                if (notes !== repository.notebooks) repository.saveNotes(notes)
                onOpen(noteId, pageId)
            }, buttonSize = 48.dp, tag = "memo-open")
        }
        HorizontalDivider(color = FolioColors.Hairline)
        key(page.id) {
            AndroidView(factory = { InkCanvasView(it) {}.also { view -> settings.apply(view); canvas = view } },
                update = { view ->
                    view.documentAspect = shape
                    view.brush = if (erasing) brushes.last() else pen
                    view.fingerDrawing = fingers
                    view.layers = page.layers; view.activeLayerId = (page.layers.lastOrNull { it.visible && !it.locked } ?: page.layers.last()).id
                    view.template = page.template; view.paperColor = page.paperColor
                    view.onStrokesChanged = ::write
                    // The lasso eraser can take these too.
                    view.onObjectsChanged = { texts, images -> save { it.copy(texts = texts, images = images) } }
                    view.onBlocksChanged = { blocks, strokes, texts, images -> save { it.copy(blocks = blocks, strokes = strokes, texts = texts, images = images) } }
                    view.onPenDown = { if (FingerDrawing.penUsed(preferences)) { fingers = false; Toast.makeText(context, R.string.pen_detected_finger_writing_off, Toast.LENGTH_LONG).show() } }
                    view.onPenButton = { when (it) { PenClickAction.SwitchEraser, PenClickAction.PreviousTool -> { view.flushInput(); erasing = !erasing }; PenClickAction.Undo -> undo(); else -> Unit } }
                    if (!view.hasPendingEdits) { view.texts = page.texts; view.images = page.images; view.blocks = page.blocks; view.strokes = page.strokes }
                },
                modifier = Modifier.fillMaxWidth().weight(1f).clipToBounds().background(Color(PagePaper.argb(page.paperColor))).testTag("calendar-memo-page"))
        }
    }
    // A stroke under way when the day changes or the calendar is left is kept.
    DisposableEffect(Unit) { onDispose { canvas?.flushInput() } }
}

/** How the person's pen writes, as set for the notebooks. */
private class MemoInput(private val preferences: SharedPreferences) {
    fun apply(view: InkCanvasView) {
        view.mode = CanvasMode.Write
        view.threshold = preferences.getFloat("threshold", defaultPressureProfile.threshold)
        view.pressureCurveEnabled = preferences.getBoolean("pressureCurveEnabled", true)
        view.pressureCurve = preferences.loadResponseCurve(CurveChannel.Pressure, defaultPressureCurve)
        view.velocityCurveEnabled = preferences.getBoolean("velocityCurveEnabled", false)
        view.velocityCurve = preferences.loadResponseCurve(CurveChannel.Velocity, defaultVelocityCurve, view.velocityCurveEnabled)
        view.tiltCurveEnabled = preferences.getBoolean("tiltCurveEnabled", false)
        view.tiltCurve = preferences.loadResponseCurve(CurveChannel.Tilt, defaultTiltCurve, view.tiltCurveEnabled)
        view.eraserMode = EraserMode.Stroke
        view.eraserWidth = preferences.getFloat("eraserWidth", 22f).coerceIn(4f, 80f)
        view.penButtons = PenButtonSettings.read(preferences)
    }
}
