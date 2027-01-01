package com.allient.folio

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.allient.folio.SpacedRepetition.Grade
import java.time.LocalDate

/** Today as days since 1970-01-01 in the device's time zone, the day count [SpacedRepetition] works in. */
internal fun studyToday(): Int = LocalDate.now().toEpochDay().toInt()

/** The covers of [notebook] in page order, top to bottom, with their pages. */
internal fun flashcards(notebook: Notebook): List<Pair<NotebookPage, InkBlock>> =
    notebook.pages.flatMap { page -> page.blocks.filter { it.kind == InkBlock.Cover }.sortedWith(compareBy({ it.y }, { it.x })).map { page to it } }

/** Ids of the covers due on [today], in the order a review asks them. */
internal fun dueFlashcards(notebook: Notebook, today: Int = studyToday()): List<String> =
    SpacedRepetition.queue(flashcards(notebook), { SpacedRepetition.decode(it.second.review) }, today).map { it.second.id }

/**
 * The bar over the page during a flashcard review. Before the answer it shows the card's place and Show answer (a tap on
 * the marked cover does the same); after, the four ratings with the days until the card comes back. With nothing left it
 * says so. Changes are announced, since the page itself changes without focus moving.
 */
@Composable
internal fun ReviewBar(
    position: Int,
    total: Int,
    answered: Boolean,
    review: SpacedRepetition.Review?,
    /** The last day before an exam to ask this card, or null; see SpacedRepetition.beforeExam. */
    latest: Int?,
    finished: Boolean,
    onShow: () -> Unit,
    onGrade: (Grade) -> Unit,
    onDone: () -> Unit,
    /** At the bottom, away from a card at the top of the page; until it is dragged somewhere. */
    low: Boolean,
    /** Days until the next card, said at the end. */
    next: Int? = null,
) {
    DraggedBar(low) { dragged ->
        // One width and two lines over the buttons, before and after the answer, so the bar stays still under the finger.
        Surface(dragged.widthIn(max = 440.dp).fillMaxWidth().testTag("review-bar"), shape = RoundedCornerShape(28.dp), color = FolioColors.SurfaceRaised, contentColor = FolioColors.Ink, shadowElevation = 6.dp) {
            Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
                Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp).size(32.dp, 4.dp).background(FolioColors.Line, CircleShape))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(start = 8.dp, top = 4.dp, bottom = 10.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                        Text(stringResource(if (finished) R.string.review_finished else if (answered) R.string.study_example_remembered else R.string.study_example_ask),
                            fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val detail = when {
                            finished -> next?.let { stringResource(R.string.review_next, pluralStringResource(R.plurals.review_days, it, it)) }
                            // What the days on the buttons mean.
                            answered -> stringResource(R.string.review_comes_back)
                            else -> stringResource(R.string.review_position, position, total)
                        }
                        if (detail != null) Text(detail, if (finished) Modifier.testTag("review-next") else Modifier, fontSize = 13.sp, lineHeight = 18.sp, color = FolioColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    // Leaving is a cross here: Done beside the ratings read as one of them.
                    if (!finished) InkToolButton(InkIcon.Close, stringResource(R.string.review_close), onDone, tag = "review-done")
                }
                when {
                    finished -> BarButton(stringResource(R.string.editor_study_done), "review-done", onDone)
                    !answered -> BarButton(stringResource(R.string.review_show), "review-show", onShow)
                    else -> RateButtons(review, studyToday(), latest, onGrade = onGrade)
                }
            }
        }
    }
}

@Composable
private fun BarButton(label: String, tag: String, onClick: () -> Unit) =
    Button(onClick, Modifier.fillMaxWidth().height(RateHeight).testTag(tag), shape = CircleShape) { Text(label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }

private val RateHeight = 60.dp

/**
 * How it went, as one group of four joined buttons, from forgotten to easy, each with the day the card comes back. Good is
 * the usual answer and the filled one. The same in the notebook's review bar and the review of all cards.
 */
@Composable
internal fun RateButtons(review: SpacedRepetition.Review?, today: Int, latest: Int?, modifier: Modifier = Modifier, onGrade: (Grade) -> Unit) =
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Grade.entries.forEachIndexed { i, grade ->
            val days = SpacedRepetition.interval(review, grade, today, latest); val good = grade == Grade.Good
            val first = if (i == 0) 30.dp else 8.dp; val last = if (i == Grade.entries.lastIndex) 30.dp else 8.dp
            Column(Modifier.weight(1f).height(RateHeight).clip(RoundedCornerShape(topStart = first, bottomStart = first, topEnd = last, bottomEnd = last))
                .background(if (good) MaterialTheme.colorScheme.primary else FolioColors.AccentSoft).clickable(role = Role.Button) { onGrade(grade) }
                .testTag("review-${grade.name.lowercase()}").padding(horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                val ink = if (good) MaterialTheme.colorScheme.onPrimary else FolioColors.Ink
                Text(stringResource(gradeName(grade)), color = ink, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (days == 0) stringResource(R.string.review_soon) else pluralStringResource(R.plurals.review_days, days, days),
                    color = if (good) ink else FolioColors.Muted, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }

internal fun gradeName(grade: Grade) = when (grade) {
    Grade.Again -> R.string.review_again
    Grade.Hard -> R.string.review_hard
    Grade.Good -> R.string.review_good
    Grade.Easy -> R.string.review_easy
}

/** Days until the first card of [notebook] comes back, or null without one that does. */
internal fun nextCards(notebook: Notebook, today: Int = studyToday()): Int? = flashcards(notebook).mapNotNull { SpacedRepetition.decode(it.second.review)?.due }.filter { it > today }.minOrNull()?.minus(today)

/**
 * A bar over the page at its top, or its bottom when [low], that can be dragged by any part of it and then stays there, never
 * out of the page. Its place is a share of the free room, so it is still in sight after a turn. Only the bar takes touches.
 */
@Composable
private fun DraggedBar(low: Boolean, bar: @Composable (Modifier) -> Unit) {
    var room by remember { mutableStateOf(IntSize.Zero) }; var size by remember { mutableStateOf(IntSize.Zero) }; var at by remember { mutableStateOf(Offset.Zero) }
    // Below zero until it is dragged.
    var x by rememberSaveable { mutableFloatStateOf(-1f) }; var y by rememberSaveable { mutableFloatStateOf(-1f) }
    Box(Modifier.fillMaxSize().padding(12.dp).onSizeChanged { room = it }) {
        fun free() = Offset((room.width - size.width).coerceAtLeast(1).toFloat(), (room.height - size.height).coerceAtLeast(1).toFloat())
        bar((if (x < 0f) Modifier.align(if (low) Alignment.BottomCenter else Alignment.TopCenter) else Modifier.align(Alignment.TopStart).offset { free().let { IntOffset((x * it.x).toInt(), (y * it.y).toInt()) } })
            .onSizeChanged { size = it }.onGloballyPositioned { at = it.positionInParent() }
            .pointerInput(Unit) {
                var place = Offset.Zero
                detectDragGestures(onDragStart = { place = at }) { change, drag ->
                    change.consume(); val free = free()
                    place += drag; x = (place.x / free.x).coerceIn(0f, 1f); y = (place.y / free.y).coerceIn(0f, 1f)
                }
            })
    }
}
