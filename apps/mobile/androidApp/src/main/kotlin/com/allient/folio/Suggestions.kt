package com.allient.folio

import android.content.Context
import android.os.SystemClock
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/** The notes a [Suggestion] may be added to. For the main thread. */
internal interface SuggestedNotes {
    /** Whether the person can be asked now, and the notes here are those of now. */
    fun ready(): Boolean
    /** A note that is not in Trash. */
    fun note(id: String): Notebook?
    /** [page] with [suggestion] on it, or null when it can't go there. */
    fun with(note: Notebook, page: NotebookPage, suggestion: Suggestion): NotebookPage?
    /** Whether the editor can undo what is added to [page] now. */
    fun undoable(note: Notebook, page: NotebookPage): Boolean = false
    /** Puts [page] in the place of the one it was made from. */
    fun put(note: Notebook, page: NotebookPage)
}

/** The library's own notes. [open] is the note in the editor, which gets the addition as a step to undo. */
internal class LibrarySuggestions(private val context: Context, private val repository: NotebookViewModel, private val inFront: () -> Boolean, private val open: () -> String?) : SuggestedNotes {
    // A book or a board in front has the notes for itself: what it changed comes here only when it closes.
    override fun ready() = inFront() && !repository.loading && repository.loadError == null && !repository.importing
    override fun note(id: String) = repository.notebooks.firstOrNull { it.id == id && it.deletedAt == 0L }
    override fun with(note: Notebook, page: NotebookPage, suggestion: Suggestion): NotebookPage? {
        val shape = when {
            note.infiniteCanvas -> 1.6f
            note.pageAspect > 0f -> note.pageAspect
            else -> FullPageShape.read(context.getSharedPreferences("editor", Context.MODE_PRIVATE), context)?.first ?: 1.6f
        }
        return page.withSuggestion(suggestion, shape, note.infiniteCanvas) { line, like -> HandwritingLayout.width(line, like) }
    }
    override fun undoable(note: Notebook, page: NotebookPage) = open() == note.id && (note.lastViewedPageId?.takeIf { id -> note.pages.any { it.id == id } } ?: note.pages.first().id) == page.id
    override fun put(note: Notebook, page: NotebookPage) = repository.replacePage(note.id, page, undoable = open() == note.id)
}

/** What the person is asked: whether [computer] may add [suggestion] to page [number] of the note [title]. [undoable]: Undo takes it away again. */
internal class SuggestionQuestion(val computer: String, val title: String, val number: Int, val suggestion: Suggestion, val undoable: Boolean, val end: (SuggestionEnd) -> Unit) {
    val since = SystemClock.elapsedRealtime()
}

/**
 * Asks the person about each [Suggestion], one at a time and without a queue. Nothing is added without a yes to a question that
 * showed all of the text. After [MAX_REFUSED] in a row without a yes no more are taken until the sharing starts again. For the main thread.
 */
internal class SuggestionDesk(private val notes: SuggestedNotes) {
    var question by mutableStateOf<SuggestionQuestion?>(null); private set
    private var refused = 0

    fun ask(computer: String, suggestion: Suggestion, end: (SuggestionEnd) -> Unit) {
        val note = notes.note(suggestion.note); val at = note?.pages?.indexOfFirst { it.id == suggestion.page } ?: -1
        when {
            refused >= MAX_REFUSED -> end(SuggestionEnd.NoMore)
            question != null || !notes.ready() -> end(SuggestionEnd.NotNow)
            note == null || at < 0 -> end(SuggestionEnd.Gone)
            notes.with(note, note.pages[at], suggestion) == null -> end(SuggestionEnd.NoRoom)
            else -> question = SuggestionQuestion(computer, note.title, at + 1, suggestion, notes.undoable(note, note.pages[at]), end)
        }
    }

    /** A yes counts only once the question was there long enough to read: it may have come up under a writing pen. */
    fun answer(asked: SuggestionQuestion, yes: Boolean) {
        if (question !== asked || yes && SystemClock.elapsedRealtime() - asked.since < BrowserShare.READING_MS) return
        finish(if (yes) add(asked.suggestion) else SuggestionEnd.Declined)
    }
    fun unanswered(asked: SuggestionQuestion) { if (question === asked) finish(SuggestionEnd.Unanswered) }

    /** The computer is gone: there is nobody to tell. It counts, or hanging up each time would let it ask for ever. */
    fun withdraw() { if (question != null) { question = null; refused++ } }
    /** The computer took back the one with this [id]. */
    fun withdraw(id: String) { if (question?.suggestion?.id == id) finish(SuggestionEnd.Unanswered) }
    fun forget() { question = null; refused = 0 }

    private fun finish(how: SuggestionEnd) {
        val asked = question ?: return
        question = null; refused = if (how == SuggestionEnd.Added) 0 else refused + 1
        asked.end(how)
    }

    /** The page may have changed since the question came up, so it is looked at again. */
    private fun add(suggestion: Suggestion): SuggestionEnd {
        if (!notes.ready()) return SuggestionEnd.NotNow
        val note = notes.note(suggestion.note); val page = note?.pages?.firstOrNull { it.id == suggestion.page } ?: return SuggestionEnd.Gone
        notes.put(note, notes.with(note, page, suggestion) ?: return SuggestionEnd.NoRoom)
        return SuggestionEnd.Added
    }

    companion object {
        const val MAX_REFUSED = 3
        /** Less than the computer waits. */
        const val PATIENCE_MS = 120_000L
    }
}

/**
 * Asks about the suggestion that waits, if any, over the library or an open note. Add works only once the end of the text was
 * on the screen: on a small screen or with big letters it says how much there is and has to be scrolled.
 */
@Composable
internal fun SuggestionDialog(desk: SuggestionDesk?) {
    val asked = desk?.question ?: return
    var ready by remember(asked) { mutableStateOf(false) }; var seen by remember(asked) { mutableStateOf(false) }; var lines by remember(asked) { mutableIntStateOf(0) }
    val scroll = remember(asked) { ScrollState(0) }
    LaunchedEffect(asked) { delay(BrowserShare.READING_MS); ready = true; delay(SuggestionDesk.PATIENCE_MS); desk.unanswered(asked) }
    // Before it was laid out its length counts as endless.
    LaunchedEffect(asked) { snapshotFlow { scroll.viewportSize > 0 && scroll.value >= scroll.maxValue - 1 }.first { it }; seen = true }
    Dialog({ desk.answer(asked, false) }, DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false)) {
        // A touch that comes through another app's window is no answer.
        val window = LocalView.current.rootView; SideEffect { window.filterTouchesWhenObscured = true }
        FolioDialogSurface(Modifier.semantics { testTagsAsResourceId = true }.padding(16.dp).widthIn(max = 520.dp).fillMaxWidth().testTag("suggestion")) {
            Column(Modifier.padding(24.dp)) {
                Column(Modifier.weight(1f, fill = false).moreBelow(scroll, MaterialTheme.colorScheme.surfaceContainerHigh).verticalScroll(scroll).testTag("suggestion-scroll")) {
                    Text(stringResource(R.string.suggestion_title), Modifier.semantics { heading() }, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold, color = FolioColors.Ink)
                    Text(stringResource(if (asked.suggestion.sticky) R.string.suggestion_sticky else R.string.suggestion_text, asked.computer, asked.number, asked.title), Modifier.padding(top = 6.dp), fontSize = 14.sp, lineHeight = 21.sp, color = FolioColors.Muted)
                    Text(asked.suggestion.text, Modifier.padding(vertical = 16.dp).fillMaxWidth().border(1.dp, FolioColors.Line, RoundedCornerShape(12.dp)).padding(14.dp).testTag("suggestion-text"),
                        fontSize = 15.sp, lineHeight = 22.sp, color = FolioColors.Ink, onTextLayout = { lines = it.lineCount })
                    Text(stringResource(if (asked.undoable) R.string.suggestion_note_undo else R.string.suggestion_note), Modifier.testTag("suggestion-note"), fontSize = 13.sp, lineHeight = 19.sp, color = FolioColors.Muted)
                }
                if (!seen && scroll.viewportSize > 0 && scroll.canScrollForward) Text(stringResource(R.string.suggestion_more, lines), Modifier.padding(top = 8.dp).testTag("suggestion-more"), fontSize = 13.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, color = FolioColors.Ink)
                Row(Modifier.padding(top = 16.dp).fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
                    OutlinedButton({ desk.answer(asked, false) }, Modifier.weight(1f).heightIn(min = 52.dp).testTag("suggestion-no")) { Text(stringResource(R.string.suggestion_no), textAlign = TextAlign.Center) }
                    Button({ desk.answer(asked, true) }, Modifier.weight(1f).heightIn(min = 52.dp).testTag("suggestion-yes"), enabled = ready && seen) { Text(stringResource(R.string.suggestion_yes), textAlign = TextAlign.Center) }
                }
            }
        }
    }
}

/** What scrolls fades into [paper] at the bottom while there is more of it. */
private fun Modifier.moreBelow(scroll: ScrollState, paper: Color) = drawWithContent {
    drawContent()
    if (scroll.canScrollForward) { val high = 56.dp.toPx().coerceAtMost(size.height); drawRect(Brush.verticalGradient(listOf(paper.copy(alpha = 0f), paper), size.height - high, size.height), Offset(0f, size.height - high), Size(size.width, high)) }
}
