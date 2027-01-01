package com.allient.folio

import android.content.SharedPreferences
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

/** What a loop drawn on the page is for: the exercise of a mistake, or the answers a new round hides. */
internal enum class Circling { Mistake, Answers }

/** The study tools of a notebook that show a bar over the page. */
internal class StudyTools {
    var circling by mutableStateOf<Circling?>(null)
    var rounds by mutableStateOf(false)
    val picks = CirclePicks()
}

/**
 * The loops drawn around what is meant, as many as the person likes. They select nothing, so there are no handles or buttons
 * over the page; each stays on the page until a tap in it takes it back. All of them are on one page, the one of [owner].
 */
internal class CirclePicks {
    class Loop(val around: List<androidx.compose.ui.geometry.Offset>, val members: GroupMembers)
    var loops by mutableStateOf(emptyList<Loop>())
    var owner: InkCanvasView? = null
    /** What is circled of [page]. */
    fun of(page: NotebookPage): ObjectClipboard = loops.map { it.members }.let { all ->
        ObjectClipboard(page.images.filter { i -> all.any { i.id in it.images } }, page.texts.filter { t -> all.any { t.id in it.texts } },
            page.strokes.filter { s -> all.any { s.id in it.strokes } }, page.blocks.filter { b -> b.kind != InkBlock.Cover && all.any { b.id in it.blocks } })
    }
}

/** Which notebook of a folder holds its mistakes, and which one what was written from memory about a note. */
internal object StudyNotebooks {
    fun mistakes(preferences: SharedPreferences, folderId: String?, notebooks: List<Notebook>, title: String): Notebook? = found(preferences, "mistakes.${folderId.orEmpty()}", notebooks)
        ?: notebooks.firstOrNull { it.deletedAt == 0L && it.folderId == folderId && it.title == title && !it.infiniteCanvas }
    fun memory(preferences: SharedPreferences, noteId: String, notebooks: List<Notebook>): Notebook? = found(preferences, "memory.$noteId", notebooks)
    fun keepMistakes(preferences: SharedPreferences, folderId: String?, id: String) = preferences.edit().putString("mistakes.${folderId.orEmpty()}", id).apply()
    fun keepMemory(preferences: SharedPreferences, noteId: String, id: String) = preferences.edit().putString("memory.$noteId", id).apply()
    private fun found(preferences: SharedPreferences, key: String, notebooks: List<Notebook>) = preferences.getString(key, null)?.let { id -> notebooks.firstOrNull { it.id == id && it.deletedAt == 0L } }
}

/** The notebook's Study panel: first what is due today, then what can be done with this page. Practice is for a page with no card left to ask: beside the review it looked like the same thing twice. */
@Composable
internal fun StudyPanel(page: NotebookPage, asked: List<String>, next: Int?, beside: Boolean, onReview: () -> Unit, onCover: () -> Unit, onPractice: () -> Unit, onMistake: () -> Unit, onRounds: () -> Unit, onMemory: () -> Unit) {
    val due = asked.size; val covers = page.blocks.filter { it.kind == InkBlock.Cover }
    if (due > 0) Column(Modifier.fillMaxWidth().background(FolioColors.Well, RoundedCornerShape(16.dp)).padding(16.dp)) {
        Text(pluralStringResource(R.plurals.study_panel_due, due, due), fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, color = ChromeInk)
        androidx.compose.material3.Button(onReview, Modifier.padding(top = 12.dp).fillMaxWidth().heightIn(min = 48.dp).testTag("study-panel-review"), shape = RoundedCornerShape(12.dp)) { Text(stringResource(R.string.study_panel_review), fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
    }
    else if (next != null) Column(Modifier.fillMaxWidth().background(FolioColors.Well, RoundedCornerShape(16.dp)).padding(16.dp).testTag("study-panel-none")) {
        Text(stringResource(R.string.editor_study_review_none), fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, color = ChromeInk)
        Text(stringResource(R.string.review_next, pluralStringResource(R.plurals.review_days, next, next)), Modifier.padding(top = 2.dp), fontSize = 14.sp, color = ChromeMuted)
    }
    ToolGroup(R.string.study_panel_page, first = due == 0 && next == null)
    ToolAction(InkIcon.CoverBox, stringResource(R.string.editor_study_draw), stringResource(R.string.editor_study_draw_detail), onClick = onCover)
    if (covers.isNotEmpty() && covers.none { it.id in asked }) ToolAction(InkIcon.Practice, stringResource(R.string.editor_study_mode), stringResource(R.string.practice_free), onClick = onPractice)
    if (beside) ToolAction(InkIcon.Memory, stringResource(R.string.memory_write), stringResource(R.string.memory_write_detail), onClick = onMemory)
    ToolGroup(R.string.study_panel_exercises)
    val rounds = StudyRounds.rounds(page).size
    // Where the answers are cards they are hidden already.
    if (covers.isEmpty() || rounds > 0) ToolAction(InkIcon.Rounds, stringResource(R.string.rounds_again), if (rounds == 0) stringResource(R.string.rounds_again_detail) else stringResource(R.string.rounds_number, StudyRounds.shown(page)), onClick = onRounds)
    ToolAction(InkIcon.Mistake, stringResource(R.string.mistake_save), stringResource(R.string.mistake_save_detail), onClick = onMistake)
}

@Composable
private fun PageBar(tag: String, modifier: Modifier, hint: String? = null, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) = Surface(modifier.widthIn(max = 640.dp).testTag(tag), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, ChromeLine), shadowElevation = 4.dp) {
    Column {
        Row(Modifier.padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) { content() }
        if (hint != null) Text(hint, Modifier.widthIn(max = 440.dp).padding(start = 18.dp, end = 18.dp, bottom = 12.dp).testTag("$tag-hint"), fontSize = 13.sp, lineHeight = 18.sp, color = ChromeMuted)
    }
}

/** Asks for loops around something and goes on with it; without one the button says that everything is meant, if [any] can be. */
@Composable
internal fun CirclingBar(what: Circling, chosen: Boolean, any: Boolean, onGo: () -> Unit, onCancel: () -> Unit, modifier: Modifier) = PageBar("circling-bar", modifier) {
    Text(stringResource(if (what == Circling.Mistake) R.string.mistake_circle else R.string.rounds_circle), Modifier.weight(1f, fill = false).padding(end = 6.dp, top = 8.dp, bottom = 8.dp), fontSize = 14.sp, lineHeight = 18.sp, maxLines = 3)
    TextButton(onCancel, Modifier.testTag("circling-cancel")) { Text(stringResource(R.string.editor_cancel), maxLines = 1) }
    TextButton(onGo, Modifier.testTag("circling-go"), enabled = chosen || any) { Text(stringResource(if (!chosen) if (what == Circling.Mistake) R.string.circling_whole else R.string.rounds_all else if (what == Circling.Mistake) R.string.mistake_go else R.string.rounds_go), fontWeight = FontWeight.SemiBold, maxLines = 1) }
}

/** The tries of the page: one tap shows what was written in another one. An empty one says what to do with it. */
@Composable
internal fun RoundsBar(page: NotebookPage, onShow: (Int) -> Unit, onNew: () -> Unit, onDone: () -> Unit, modifier: Modifier) = PageBar("rounds-bar", modifier, StudyRounds.rounds(page).let { all ->
    if (StudyRounds.written(page, all.last()) || !all.last().visible || all.size < 2) null else stringResource(R.string.rounds_hint, stringResource(R.string.rounds_number, StudyRounds.number(all[all.size - 2])!!)) }) {
    val shown = StudyRounds.shown(page)
    // The newest rounds are at the end and in sight; the others are a drag away.
    val scroll = rememberScrollState()
    androidx.compose.runtime.LaunchedEffect(scroll.maxValue) { if (scroll.maxValue < Int.MAX_VALUE) scroll.scrollTo(scroll.maxValue) }
    Row(Modifier.weight(1f, fill = false).horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
        StudyRounds.rounds(page).mapNotNull(StudyRounds::number).forEach { round ->
            TextButton({ onShow(round) }, Modifier.widthIn(min = 48.dp).testTag("round-$round"), colors = if (round == shown) androidx.compose.material3.ButtonDefaults.textButtonColors(containerColor = FolioColors.AccentSoft) else androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = ChromeInk)) { Text(stringResource(R.string.rounds_number, round), fontWeight = FontWeight.SemiBold) }
        }
    }
    if (StudyRounds.rounds(page).last().let { it.visible && StudyRounds.written(page, it) }) TextButton(onNew, Modifier.testTag("round-new")) { Text(stringResource(R.string.rounds_new), maxLines = 1, overflow = TextOverflow.Ellipsis) }
    TextButton(onDone, Modifier.testTag("rounds-done")) { Text(stringResource(R.string.editor_study_done), maxLines = 1) }
}

/** A card of the review, with a sheet to answer by hand beside it, or under it in portrait. What is written there is not kept. */
@Composable
internal fun CardAndPaper(paper: Boolean, asked: Int, modifier: Modifier, card: @Composable (Modifier) -> Unit) = BoxWithConstraints(modifier) {
    if (!paper) card(Modifier.fillMaxSize())
    else if (maxWidth > maxHeight) Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(20.dp)) { card(Modifier.weight(1f).fillMaxHeight()); AnswerPaper(asked, Modifier.weight(1f).fillMaxHeight()) }
    else Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp)) { card(Modifier.weight(1f).fillMaxWidth()); AnswerPaper(asked, Modifier.weight(1f).fillMaxWidth()) }
}

@Composable
private fun AnswerPaper(asked: Int, modifier: Modifier) {
    val context = LocalContext.current
    val preferences = remember { context.getSharedPreferences("editor", android.content.Context.MODE_PRIVATE) }
    val pen = rememberBrushPresetsState(preferences, "review").options.first()
    var strokes by remember(asked) { mutableStateOf(emptyList<InkStroke>()) }
    Box(modifier.clip(RoundedCornerShape(4.dp)).testTag("review-paper")) {
        key(asked) {
            AndroidView(factory = { InkCanvasView(it) { ink -> strokes = ink } }, modifier = Modifier.fillMaxSize(), update = { view ->
                view.onStrokesChanged = { strokes = it }
                view.brush = pen; view.threshold = preferences.getFloat("threshold", defaultPressureProfile.threshold)
                view.fingerDrawing = FingerDrawing.read(preferences); view.pinchToZoomEnabled = false
                view.layers = AnswerLayers; view.activeLayerId = AnswerLayers.first().id
                if (!view.hasPendingEdits) view.strokes = strokes
            })
        }
        if (strokes.isEmpty()) Text(stringResource(R.string.review_paper_hint), Modifier.align(Alignment.Center).padding(24.dp), color = androidx.compose.ui.graphics.Color(PagePaper.ruleColour("", small = false)), fontSize = 15.sp, textAlign = TextAlign.Center)
        else TextButton({ strokes = emptyList() }, Modifier.align(Alignment.TopEnd).heightIn(min = 48.dp).testTag("review-paper-clear")) { Text(stringResource(R.string.review_paper_clear)) }
    }
}

private val AnswerLayers = listOf(InkLayer(id = "ink", name = "Layer 1"))
