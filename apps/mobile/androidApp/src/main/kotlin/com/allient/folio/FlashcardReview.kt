package com.allient.folio

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
    modifier: Modifier = Modifier,
) {
    Surface(modifier.widthIn(max = 620.dp).testTag("review-bar"), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, ChromeLine), shadowElevation = 4.dp) {
        // Two lines, so it fits a phone: the card's place and Done, then Show answer or the four ratings together.
        Column(Modifier.padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val status = when {
                finished -> stringResource(R.string.review_finished)
                else -> stringResource(R.string.review_position, position, total)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(status, Modifier.padding(horizontal = 10.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                TextButton(onDone, Modifier.heightIn(min = 48.dp).testTag("review-done")) { Text(stringResource(R.string.editor_study_done), maxLines = 1) }
            }
            if (!finished && !answered) TextButton(onShow, Modifier.heightIn(min = 48.dp).testTag("review-show")) { Text(stringResource(R.string.review_show), maxLines = 1) }
            if (!finished && answered) Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Grade.entries.forEach { grade ->
                    val days = SpacedRepetition.interval(review, grade, studyToday(), latest)
                    TextButton({ onGrade(grade) }, Modifier.heightIn(min = 48.dp).testTag("review-${grade.name.lowercase()}"),
                        contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(stringResource(gradeName(grade)), maxLines = 1, fontWeight = if (grade == Grade.Good || grade == Grade.Again) FontWeight.Bold else FontWeight.Normal, fontSize = 14.sp)
                            Text(if (days == 0) stringResource(R.string.review_soon) else pluralStringResource(R.plurals.review_days, days, days),
                                maxLines = 1, fontSize = 11.sp, color = ChromeMuted, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
}

internal fun gradeName(grade: Grade) = when (grade) {
    Grade.Again -> R.string.review_again
    Grade.Hard -> R.string.review_hard
    Grade.Good -> R.string.review_good
    Grade.Easy -> R.string.review_easy
}
