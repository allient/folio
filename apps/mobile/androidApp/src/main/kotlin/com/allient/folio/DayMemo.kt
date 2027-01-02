package com.allient.folio

import android.content.Context
import android.content.SharedPreferences
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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

/** The notes without the page of [day]. A notebook keeps one page at least: the last one is left [blank] instead. */
internal fun withoutMemo(notebooks: List<Notebook>, day: Int, blank: NotebookPage): List<Notebook> {
    val (note, page) = ownPage(notebooks, day) ?: return notebooks
    val rest = note.pages.filter { it.id != page.id }.ifEmpty { listOf(blank.copy(id = newId(), day = day)) }
    return notebooks.map { if (it.id == note.id) it.copy(updatedAt = System.currentTimeMillis(), pages = rest) else it }
}

/**
 * The day's page to write on in the calendar itself: the page that opens with [onOpen], seen from its top, with one
 * pen, the eraser and undo. The notebook has everything else. A finger that does not write scrolls it.
 */
@Composable
internal fun DayMemo(repository: NotebookViewModel, day: Int, hand: CalendarPen, modifier: Modifier, title: (Int) -> String, onOpen: (notebookId: String, pageId: String) -> Unit) {
    key(day) { MemoPage(repository, day, hand, modifier, title, onOpen) }
}

@Composable
private fun MemoPage(repository: NotebookViewModel, day: Int, hand: CalendarPen, modifier: Modifier, title: (Int) -> String, onOpen: (notebookId: String, pageId: String) -> Unit) {
    val context = LocalContext.current
    val preferences = remember { context.getSharedPreferences("editor", Context.MODE_PRIVATE) }
    val pens = hand.pens; val pen = hand.pen
    val settings = remember { MemoInput(preferences) }
    var fingers by remember { mutableStateOf(FingerDrawing.read(preferences)) }
    val erasing = hand.erasing
    var canvas by remember { mutableStateOf<InkCanvasView?>(null) }
    val calendar = remember { context.getSharedPreferences("calendar", Context.MODE_PRIVATE) }
    var paper by remember { mutableStateOf(memoPaper(calendar)) }
    val blank = remember(paper) { NotebookPage(template = paper) }
    val page = ownPage(repository.notebooks, day)?.second ?: blank
    val shape = remember { FullPageShape.read(preferences, context)?.first ?: context.displayPortraitAspect() }

    fun save(change: (NotebookPage) -> NotebookPage) {
        val notes = repository.notebooks
        val next = withMemo(notes, day, blank, title, change)
        if (next !== notes) repository.saveNotes(next)
    }
    fun write(strokes: List<InkStroke>) = save { now ->
        if (now.strokes == strokes) now else { val before = now.strokes; hand.step(day) { save { it.copy(strokes = before) } }; now.copy(strokes = strokes) }
    }
    fun undo() { canvas?.flushInput(); hand.undo(day) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    /** Undo brings the whole page back, not only its ink. */
    fun delete() {
        canvas?.flushInput()
        val gone = ownPage(repository.notebooks, day)?.second ?: return
        repository.saveNotes(withoutMemo(repository.notebooks, day, blank))
        hand.step(day) { save { gone } }
    }
    val filled = page.strokes.isNotEmpty() || page.texts.isNotEmpty() || page.images.isNotEmpty() || page.blocks.isNotEmpty()
    if (deleting) AlertDialog({ deleting = false }, modifier = Modifier.testTag("memo-delete-ask"), title = { Text(stringResource(R.string.editor_delete_page)) }, text = { Text(stringResource(R.string.calendar_memo_delete_question)) },
        dismissButton = { PenReach { TextButton({ deleting = false }, Modifier.testTag("memo-delete-cancel")) { Text(stringResource(R.string.editor_cancel)) } } },
        confirmButton = { PenReach { TextButton({ deleting = false; delete() }, Modifier.testTag("memo-delete-confirm")) { Text(stringResource(R.string.editor_delete), color = FolioColors.Danger) } } })

    val round = RoundedCornerShape(20.dp)
    Column(modifier.clip(round).background(FolioColors.Surface).border(1.dp, FolioColors.Hairline, round).testTag("calendar-memo")) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val named = maxWidth >= 480.dp
        Row(Modifier.fillMaxWidth().height(EditorBarHeight).padding(start = if (named) 16.dp else 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (named) Text(stringResource(R.string.calendar_memo), Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = FolioColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // One pen: a tap takes it back from the eraser, another changes it for any pen of the notebook's bar.
            Box {
                var picking by remember { mutableStateOf(false) }
                Row(Modifier.testTag("memo-pen").clickable(interactionSource = null, indication = null, role = Role.Button) { if (erasing) hand.erasing = false else picking = true }
                    .semantics { contentDescription = pen.label; selected = !erasing }, verticalAlignment = Alignment.CenterVertically) {
                    // The pen of the notebook's bar, smaller: here the page is what matters.
                    Box(Modifier.size(24.dp, EditorBarHeight), contentAlignment = Alignment.Center) { StandingPen(pen.name, Color(pen.color), !erasing, modifier = Modifier.requiredSize(PenSlot, EditorBarHeight).scale(.76f), first = true, last = true) }
                    LucideGlyph(FolioIcons.Down, Modifier.size(12.dp), FolioColors.Muted)
                }
                DropdownMenu(picking, { picking = false }) {
                    pens.forEachIndexed { index, one ->
                        DropdownMenuItem({ Text(one.label) }, { picking = false; hand.penId = one.presetId }, Modifier.testTag("memo-pen-$index"),
                            leadingIcon = { Box(Modifier.size(24.dp, 40.dp).clipToBounds(), contentAlignment = Alignment.Center) { PenArt(one.name, Color(one.color), Modifier.size(13.dp, 40.dp)) } },
                            trailingIcon = if (one == pen) ({ InkSymbol(InkIcon.Check, Modifier.size(20.dp), color = FolioColors.SageStrong) }) else null)
                    }
                }
            }
            BarEraser(erasing, "memo-eraser", 40.dp, 18.dp) { hand.erasing = !erasing }
            if (!named) Spacer(Modifier.weight(1f))
            // What the page is printed with. The choice also goes for the days that have no page yet.
            Box {
                var choosing by remember { mutableStateOf(false) }
                InkToolButton(InkIcon.TodoPaper, stringResource(R.string.calendar_memo_paper), { choosing = true }, selected = choosing, buttonSize = 40.dp, iconSize = 18.dp, tag = "memo-paper")
                DropdownMenu(choosing, { choosing = false }) {
                    MEMO_PAPERS.forEach { id ->
                        DropdownMenuItem({ Text(templateName(NotebookTemplateCatalog.all.first { it.id == id })) }, {
                            choosing = false; canvas?.flushInput()
                            if (ownPage(repository.notebooks, day) != null) save { it.copy(template = id) }
                            paper = id; calendar.edit().putString("memo-paper", id).apply()
                        }, Modifier.testTag("memo-paper-$id"), trailingIcon = if (id == page.template) ({ InkSymbol(InkIcon.Check, Modifier.size(20.dp), color = FolioColors.SageStrong) }) else null)
                    }
                }
            }
            InkToolButton(InkIcon.Undo, stringResource(R.string.editor_undo), ::undo, enabled = hand.canUndo(day), buttonSize = 40.dp, iconSize = 18.dp, tint = if (!hand.canUndo(day)) FolioColors.Muted.copy(alpha = .5f) else ChromeInk, tag = "memo-undo")
            InkToolButton(InkIcon.Trash, stringResource(R.string.editor_delete_page), { deleting = true }, enabled = filled, buttonSize = 40.dp, iconSize = 18.dp, tint = if (filled) ChromeInk else FolioColors.Muted.copy(alpha = .5f), tag = "memo-delete")
            // The way to the whole page is the one filled button of the bar.
            val whole = stringResource(R.string.calendar_memo_open)
            FilledTonalIconButton({
                canvas?.flushInput()
                val (notes, noteId, pageId) = CalendarNotes.openDay(repository.notebooks, day, title, blank)
                if (notes !== repository.notebooks) repository.saveNotes(notes)
                onOpen(noteId, pageId)
            }, Modifier.padding(horizontal = 4.dp).size(34.dp).testTag("action-memo-open").semantics { contentDescription = whole }) { InkSymbol(InkIcon.Expand, Modifier.size(17.dp), color = LocalContentColor.current) }
        }
        }
        HorizontalDivider(color = FolioColors.Hairline)
        // Until something is written anywhere in the calendar, its first blank page says where the pen can go.
        val written = remember(repository.notebooks.filter { it.calendar > 0 }) { repository.notebooks.any { note -> note.calendar > 0 && note.pages.any { it.strokes.isNotEmpty() } } }
        Box(Modifier.fillMaxWidth().weight(1f)) {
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
                    view.onGroupChanged = { strokes, texts, images, blocks -> save { it.copy(strokes = strokes, texts = texts, images = images, blocks = blocks) } }
                    view.onNoteFolded = { after -> save { it.copy(strokes = after.strokes, texts = after.texts, images = after.images, blocks = after.blocks, layers = after.layers) } }
                    view.onPenDown = { if (FingerDrawing.penUsed(preferences)) { fingers = false; Toast.makeText(context, R.string.pen_detected_finger_writing_off, Toast.LENGTH_LONG).show() } }
                    view.onPenButton = { when (it) { PenClickAction.SwitchEraser, PenClickAction.PreviousTool -> { view.flushInput(); hand.erasing = !hand.erasing }; PenClickAction.Undo -> undo(); else -> Unit } }
                    if (!view.hasPendingEdits) { view.texts = page.texts; view.images = page.images; view.blocks = page.blocks; view.strokes = page.strokes }
                },
                modifier = Modifier.fillMaxSize().clipToBounds().background(Color(PagePaper.argb(page.paperColor))).testTag("calendar-memo-page"))
        }
        // It takes no touch: the pen writes through it.
        if (!written) Text(stringResource(R.string.calendar_memo_hint), Modifier.align(Alignment.BottomCenter).padding(20.dp).background(Color(PagePaper.argb(page.paperColor)), RoundedCornerShape(16.dp)).padding(horizontal = 16.dp, vertical = 8.dp).testTag("calendar-memo-hint"), fontSize = 16.sp, lineHeight = 22.sp, textAlign = TextAlign.Center, color = Color(PagePaper.legible(page.paperColor, 0xFF7C8782.toInt(), 4.5f, 1f)))
        }
    }
    // A stroke under way when the day changes or the calendar is left is kept.
    DisposableEffect(Unit) { onDispose { canvas?.flushInput() } }
}

private val MEMO_PAPERS = listOf("blank", "todo", "daily")

/** The paper a day without a page starts on. Who had chosen Day plan, offered here before, goes on with the Daily planner; pages that have it keep it. */
internal fun memoPaper(calendar: SharedPreferences): String = calendar.getString("memo-paper", null)?.let { if (it == "day-plan") "daily" else it }?.takeIf { it in MEMO_PAPERS } ?: "blank"

/** How the person's pen writes, as set for the notebooks. */
internal class MemoInput(private val preferences: SharedPreferences) {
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
