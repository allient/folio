package com.allient.folio

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The bar over the page while covers are drawn ([covering]) or studied: a hint or the revealed count, and the way out.
 * The count is announced as it changes, since it is the only feedback for a reveal besides the page itself.
 */
@Composable
internal fun StudyBar(
    covering: Boolean,
    revealed: Int,
    total: Int,
    onRevealAll: () -> Unit,
    onHideAll: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    /** Asks the parts just covered, right away. */
    onTry: () -> Unit = {},
) {
    Surface(modifier.widthIn(max = 560.dp).testTag("study-bar"), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, ChromeLine), shadowElevation = 4.dp) {
        Row(Modifier.padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                when {
                    // How many there are says that the last drag made a card.
                    covering -> if (total == 0) stringResource(R.string.editor_study_drag_hint) else pluralStringResource(R.plurals.editor_study_count, total, total)
                    revealed == 0 -> stringResource(R.string.editor_study_tap_hint)
                    else -> stringResource(R.string.editor_study_progress, revealed, total)
                },
                Modifier.weight(1f, fill = false).padding(end = 6.dp).semantics { liveRegion = LiveRegionMode.Polite },
                fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (!covering && total > 0) {
                if (revealed < total) TextButton(onRevealAll, Modifier.testTag("study-reveal-all")) { Text(stringResource(R.string.editor_study_reveal_all), maxLines = 1) }
                else TextButton(onHideAll, Modifier.testTag("study-hide-all")) { Text(stringResource(R.string.editor_study_hide_all), maxLines = 1) }
            }
            if (covering && total > 0) TextButton(onTry, Modifier.testTag("study-try")) { Text(stringResource(R.string.study_example_try), fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, maxLines = 1) }
            TextButton(onDone, Modifier.testTag("study-done")) { Text(stringResource(R.string.editor_study_done), maxLines = 1) }
        }
    }
}

/**
 * Says what became of the parts just covered once the bar for covering is gone, with the way to be asked them. It leaves
 * with the next stroke, with the page or with its ×.
 */
@Composable
internal fun CardsMadeBar(page: NotebookPage, covering: Boolean, busy: Boolean, onReview: (List<String>) -> Unit, modifier: Modifier = Modifier, onCoverAnswers: () -> Unit = {}) {
    val covers = page.blocks.filter { it.kind == InkBlock.Cover }
    // The covers there were when covering began; null while there is nothing to say.
    var before by rememberSaveable(page.id) { mutableStateOf<List<String>?>(null) }
    var strokes by rememberSaveable(page.id) { mutableStateOf(0) }
    LaunchedEffect(page.id, covering) { if (covering && before == null) before = covers.map { it.id }; if (covering) strokes = page.strokes.size }
    val made = before?.let { old -> covers.filter { it.review.isEmpty() && it.id !in old }.map { it.id } }.orEmpty()
    // On card paper the answers are covered with one tap; before anything is written it says where to write.
    val ready = CardPaper.ready(page)
    val start = page.template == CardPaper.ID && page.strokes.isEmpty() && page.texts.isEmpty() && page.blocks.isEmpty()
    if (!covering && !busy && (ready > 0 || start)) {
        Surface(modifier.widthIn(max = 560.dp).testTag("study-paper"), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, ChromeLine), shadowElevation = 4.dp) {
            Row(Modifier.padding(start = 18.dp, end = if (start) 18.dp else 6.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (start) stringResource(R.string.study_paper_hint) else pluralStringResource(R.plurals.study_paper_ready, ready, ready), Modifier.weight(1f, fill = false).semantics { liveRegion = LiveRegionMode.Polite },
                    fontSize = 14.sp, lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!start) TextButton({ before = covers.map { it.id }; strokes = page.strokes.size; onCoverAnswers() }, Modifier.testTag("study-paper-done")) { Text(stringResource(R.string.editor_study_done), fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, maxLines = 1) }
            }
        }
        return
    }
    if (covering || busy || made.isEmpty() || page.strokes.size != strokes) return
    Surface(modifier.widthIn(max = 560.dp).testTag("study-made"), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, ChromeLine), shadowElevation = 4.dp) {
        Row(Modifier.padding(start = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(pluralStringResource(R.plurals.study_cards_made, made.size, made.size), Modifier.weight(1f, fill = false).padding(end = 6.dp).semantics { liveRegion = LiveRegionMode.Polite },
                fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            TextButton({ before = null; onReview(made) }, Modifier.testTag("study-made-review")) { Text(stringResource(R.string.study_panel_review), fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, maxLines = 1) }
            val close = stringResource(R.string.editor_study_done)
            androidx.compose.material3.IconButton({ before = null }, Modifier.testTag("study-made-close")) {
                LucideGlyph(FolioIcons.Close, Modifier.size(18.dp).semantics { contentDescription = close }, ChromeMuted)
            }
        }
    }
}

/** Starts covering in the notebook the Study screen opened for that, once. */
@Composable
internal fun MakeCardsWhenAsked(notebookId: String, start: () -> Unit) {
    val study = StudyStore.get(LocalContext.current)
    LaunchedEffect(notebookId, study.makingCardsIn) { if (study.makingCardsIn == notebookId) { study.makingCardsIn = null; start() } }
}

/** The way to the pages that explain Study, at the foot of the notebook's Study panel. */
@Composable
internal fun StudyHelp() {
    var open by rememberSaveable { mutableStateOf(false) }
    TextButton({ open = true }, Modifier.testTag("study-help")) { Text(stringResource(R.string.editor_study_how)) }
    if (open) com.allient.folio.home.StudyGuide { open = false }
}
