package com.allient.folio

import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.roundToInt

/**
 * A second note beside the one being edited, written on with the same pens. It has its own steps to undo; the one Undo
 * button takes the side the pen wrote on last ([last]), then the other.
 */
internal class BesideState(private val preferences: SharedPreferences) {
    var noteId by mutableStateOf<String?>(null)
        private set
    var pageId by mutableStateOf<String?>(null)
    var choosing by mutableStateOf(false)
    var portion by mutableFloatStateOf(preferences.getFloat("besidePortion", .5f).coerceIn(SplitShares))
        private set
    private var undoSteps by mutableStateOf(emptyList<NotebookPage>())
    private var redoSteps by mutableStateOf(emptyList<NotebookPage>())
    /** Whether the pen wrote here last, and not on the note itself. */
    var last by mutableStateOf(false)
    /** Only the second note shows: writing from memory, until the two are compared. */
    var alone by mutableStateOf(false)
    var canvas: InkCanvasView? = null
    /** Shows a page and saves it, without a step to undo; set by the pane while it is on the screen. */
    var put: ((NotebookPage) -> Unit)? = null
    private var roomChangedAt = 0L
    /** True while the pages take their new size: the list of the Scroll layout must not change page then (as beside the web). */
    val settling: Boolean get() = android.os.SystemClock.uptimeMillis() - roomChangedAt < 600

    /** The note last seen beside [note]. */
    fun partner(note: String): String? = preferences.getString("besideNote.$note", null)

    fun open(note: String, beside: String, page: String? = null) {
        canvas?.flushInput(); forget()
        roomChangedAt = android.os.SystemClock.uptimeMillis()
        noteId = beside; pageId = page; choosing = false; alone = false
        preferences.edit().putString("besideNote.$note", beside).apply()
    }
    fun close() { canvas?.flushInput(); forget(); roomChangedAt = android.os.SystemClock.uptimeMillis(); noteId = null; pageId = null; alone = false }
    fun share(value: Float) { roomChangedAt = android.os.SystemClock.uptimeMillis(); portion = value.coerceIn(SplitShares); preferences.edit().putFloat("besidePortion", portion).apply() }
    fun turnTo(page: String) { canvas?.flushInput(); forget(); pageId = page }
    private fun forget() { undoSteps = emptyList(); redoSteps = emptyList(); last = false }

    /** The page was [before] the change the pen just made. */
    fun changed(before: NotebookPage) { undoSteps = (undoSteps + before).takeLast(80); redoSteps = emptyList(); last = true }
    /** Whether Undo is about this side; [here]: the note itself has something to undo too. */
    fun undoes(here: Boolean) = undoSteps.isNotEmpty() && (last || !here)
    fun redoes(here: Boolean) = redoSteps.isNotEmpty() && (last || !here)
    fun undo(now: NotebookPage) { undoSteps.lastOrNull()?.let { undoSteps = undoSteps.dropLast(1); redoSteps = redoSteps + now; last = true; put?.invoke(it) } }
    fun redo(now: NotebookPage) { redoSteps.lastOrNull()?.let { redoSteps = redoSteps.dropLast(1); undoSteps = undoSteps + now; last = true; put?.invoke(it) } }
    /** The page as it is on the screen. */
    var page: (() -> NotebookPage)? = null
    fun undo() { canvas?.flushInput(); page?.let { undo(it()) } }
    fun redo() { canvas?.flushInput(); page?.let { redo(it()) } }
}

/** What the pane beside a note needs from the editor. */
internal class BesideHost(
    val notebooks: () -> List<Notebook>,
    /** Saves one page, or a page added at the end, of another note. */
    val save: (noteId: String, page: NotebookPage) -> Unit,
    /** Sets the pens, the eraser and the way of writing of the editor on a view. */
    val pen: (InkCanvasView) -> Unit,
    /** Puts what is on a page of the note beside on the page being edited. */
    val copy: (NotebookPage) -> Unit,
    val swap: (noteId: String, pageId: String) -> Unit,
    /** Makes an empty note to try things on, and gives its id. */
    val draft: () -> String,
)

/** [note] with the second note next to it, above it in portrait. Without one it is only [note]. */
@Composable
internal fun BesideSplit(state: BesideState, host: BesideHost, current: Notebook, preferences: SharedPreferences, modifier: Modifier, note: @Composable () -> Unit) {
    val density = LocalDensity.current
    var room by remember { mutableStateOf(IntSize.Zero) }
    // Never the same note on both sides: two editors of one page would write over each other.
    val other = state.noteId?.takeIf { it != current.id }?.let { id -> host.notebooks().firstOrNull { it.id == id && it.deletedAt == 0L } }
    LaunchedEffect(state.noteId, other == null) { if (state.noteId != null && other == null) state.close() }
    val beside = room.width > room.height
    val divider = with(density) { DividerSize.roundToPx() }
    val along = if (beside) room.width else room.height
    val share = ((along - divider) * state.portion).roundToInt().coerceAtLeast(0)
    val taken = with(density) { (if (other != null) share + divider else 0).toDp() }
    Box(modifier.clipToBounds().onSizeChanged { room = it }) {
        Box(Modifier.fillMaxSize().padding(top = if (beside) 0.dp else taken, end = if (beside) taken else 0.dp)) { note() }
        if (other == null || room == IntSize.Zero) return@Box
        val place = IntOffset(if (beside && !state.alone) room.width - share else 0, 0)
        // The note keeps its place under the sheet, so comparing does not lay it out again.
        val size = with(density) { if (state.alone) Modifier.fillMaxSize() else if (beside) Modifier.size(share.toDp(), room.height.toDp()) else Modifier.size(room.width.toDp(), share.toDp()) }
        BesidePane(state, host, current, other, preferences, Modifier.offset { place }.then(size).testTag("beside-pane"))
        androidx.activity.compose.BackHandler(state.alone) { state.alone = false }
        if (!state.alone) SplitDivider(beside, along, share, divider, stringResource(R.string.beside_divider), "beside-divider", state::share)
    }
}

@Composable
private fun BesidePane(state: BesideState, host: BesideHost, current: Notebook, note: Notebook, preferences: SharedPreferences, modifier: Modifier) = Column(modifier.background(FolioColors.Surface)) {
    val index = note.pages.indexOfFirst { it.id == (state.pageId ?: note.lastViewedPageId) }.coerceAtLeast(0)
    val saved = note.pages[index]
    var page by rememberEditedPage(saved)
    state.page = { page }
    state.put = { page = it; host.save(note.id, it) }
    fun apply(next: NotebookPage) { if (next != page) { state.changed(page); page = next; host.save(note.id, next) } }
    val layer = remember(page.id, page.layers) { page.layers.firstOrNull { it.id == "ink" && it.visible && !it.locked } ?: page.layers.firstOrNull { it.visible && !it.locked } ?: page.layers.first() }
    Row(Modifier.fillMaxWidth().height(48.dp).padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) { state.canvas?.flushInput(); state.choosing = true }.heightIn(min = 48.dp).padding(horizontal = 8.dp).testTag("beside-title"), verticalAlignment = Alignment.CenterVertically) {
            Text(note.title, Modifier.weight(1f, fill = false), color = ChromeInk, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            InkSymbol(InkIcon.Down, Modifier.padding(start = 4.dp).size(16.dp), ChromeMuted)
        }
        if (!note.infiniteCanvas) {
            InkToolButton(InkIcon.Previous, stringResource(R.string.editor_previous_page), { state.turnTo(note.pages[index - 1].id) }, enabled = index > 0, tag = "beside-previous")
            Text("${index + 1} / ${note.pages.size}", color = ChromeInk, fontSize = 13.sp, maxLines = 1)
            if (index < note.pages.lastIndex) InkToolButton(InkIcon.Next, stringResource(R.string.editor_next_page), { state.turnTo(note.pages[index + 1].id) }, tag = "beside-next")
            else InkToolButton(InkIcon.PlusSmall, stringResource(R.string.editor_add_page), { state.canvas?.flushInput(); val added = page.blankLike(); host.save(note.id, added); state.turnTo(added.id) }, tag = "beside-add-page")
        }
        if (state.alone) androidx.compose.material3.TextButton({ state.canvas?.flushInput(); state.alone = false }, Modifier.testTag("beside-compare")) { Text(stringResource(R.string.memory_compare), fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
        else InkToolButton(InkIcon.Copy, stringResource(R.string.beside_copy), { state.canvas?.flushInput(); host.copy(page) }, enabled = page.strokes.isNotEmpty() || page.texts.isNotEmpty() || page.images.isNotEmpty(), tag = "beside-copy")
        if (!state.alone) InkToolButton(InkIcon.SwapSides, stringResource(R.string.beside_swap), { state.canvas?.flushInput(); host.swap(note.id, page.id) }, tag = "beside-swap")
        InkToolButton(InkIcon.Close, stringResource(R.string.beside_close), state::close, tag = "beside-close")
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(ChromeLine))
    var size by remember { mutableStateOf(IntSize.Zero) }
    val frame = rememberPageFrame(preferences, note.widePageAspect, note.infiniteCanvas, focusMode = false, inSplitView = true, size.width, size.height, endlessPage = InfinitePaper.fixedWidth(page.template))
    // A tall pane shows the whole page, a flat one (above the note, in portrait) its full width, and scrolls.
    val width = when {
        note.infiniteCanvas -> frame.widthPx
        size.height > size.width -> PageFit.pageWidth(PageFit.SCREEN, size.width, size.height, frame.aspect, 0)
        else -> 0
    }
    Box(Modifier.fillMaxSize().clipToBounds().onSizeChanged { size = it }) {
        if (size.width > 0) key(note.id, page.id) {
            AndroidView(factory = { InkCanvasView(it) { strokes -> apply(page.copy(strokes = strokes)) }.also { view -> state.canvas = view } }, modifier = Modifier.fillMaxSize().background(Color(PagePaper.argb(page.paperColor))), update = { view ->
                host.pen(view)
                view.infiniteCanvas = note.infiniteCanvas; view.documentAspect = frame.aspect; view.pageWidthPx = width
                view.onStrokesChanged = { strokes -> apply(page.copy(strokes = strokes.filter { s -> page.layers.any { it.id == s.layerId } })) }
                view.onObjectsChanged = { texts, images -> apply(page.copy(texts = texts, images = images)) }
                view.onBlocksChanged = { blocks, strokes, texts, images -> apply(page.copy(blocks = blocks, strokes = strokes, texts = texts, images = images)) }
                view.onGroupChanged = { strokes, texts, images, blocks -> apply(StickyFold.tidy(page.copy(strokes = strokes, texts = texts, images = images, blocks = blocks))) }
                view.onNoteFolded = { apply(page.copy(strokes = it.strokes, texts = it.texts, images = it.images, blocks = it.blocks, layers = it.layers)) }
                view.layers = page.layers; view.activeLayerId = layer.id; view.template = page.template; view.paperColor = page.paperColor
                view.singlePageFingerSwipeEnabled = !note.infiniteCanvas
                view.onHorizontalFingerSwipe = { by -> note.pages.getOrNull(index + by)?.let { state.turnTo(it.id) } }
                if (!view.hasPendingEdits) { view.texts = page.texts; view.images = page.images; view.blocks = page.blocks; view.strokes = page.strokes }
            })
        }
        // An empty sheet says what it is for, until the pen starts.
        if (state.alone && page.strokes.isEmpty() && page.texts.isEmpty() && page.images.isEmpty() && page.blocks.isEmpty())
            Text(stringResource(R.string.memory_hint, stringResource(R.string.memory_compare)), Modifier.align(Alignment.TopCenter).padding(horizontal = 32.dp, vertical = 56.dp).widthIn(max = 420.dp).testTag("memory-hint"),
                color = Color(PagePaper.inkOn(page.paperColor, 0xFF232927.toInt())).copy(alpha = .6f), fontSize = 18.sp, lineHeight = 26.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** Which note to put beside [current]: an empty one to try things on, or one of the library. */
@Composable
internal fun BesidePicker(current: Notebook, notebooks: List<Notebook>, onPick: (String) -> Unit, onDraft: () -> Unit, onDismiss: () -> Unit) = ToolDialog(stringResource(R.string.beside_choose), onDismiss, expanded = true, tag = "Beside") {
    var query by rememberSaveable { mutableStateOf("") }
    val notes = remember(notebooks, current.id) { notebooks.filter { it.id != current.id && it.deletedAt == 0L }.sortedByDescending { maxOf(it.openedAt, it.updatedAt) } }
    val shown = notes.filter { query.isBlank() || it.title.contains(query.trim(), ignoreCase = true) }
    Column(Modifier.fillMaxWidth()) {
        BesideRow(stringResource(R.string.beside_draft), "", "beside-draft", onDraft) { InkSymbol(InkIcon.PlusSmall, Modifier.size(24.dp), ChromeInk) }
        OutlinedTextField(query, { query = it.take(100) }, Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("beside-search"), singleLine = true, placeholder = { Text(stringResource(R.string.beside_search)) })
        shown.take(60).forEach { note ->
            BesideRow(note.title, stringResource(if (note.infiniteCanvas) R.string.editor_kind_canvas else R.string.editor_kind_notebook), "beside-note-${note.title}", { onPick(note.id) }) {
                NotebookPageThumbnail(note.pages.firstOrNull { it.id == note.lastViewedPageId } ?: note.pages.first(), Modifier.fillMaxSize(), pageAspect = note.widePageAspect)
            }
        }
        if (shown.isEmpty()) Text(stringResource(R.string.beside_none), Modifier.padding(12.dp), color = ChromeMuted, fontSize = 14.sp)
    }
}

@Composable
private fun BesideRow(title: String, detail: String, tag: String, onClick: () -> Unit, picture: @Composable () -> Unit) = Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 72.dp).padding(8.dp).testTag(tag), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.size(40.dp, 56.dp).clip(RoundedCornerShape(6.dp)).background(FolioColors.Well), contentAlignment = Alignment.Center) { picture() }
    Column(Modifier.padding(start = 16.dp).weight(1f)) {
        Text(title, color = ChromeInk, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (detail.isNotEmpty()) Text(detail, color = ChromeMuted, fontSize = 13.sp)
    }
}
