package com.allient.folio.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.allient.folio.CardCount
import com.allient.folio.FolioColors
import com.allient.folio.FolioIcons
import com.allient.folio.LucideGlyph
import com.allient.folio.MarkerChip
import com.allient.folio.SessionRuler
import com.allient.folio.StudyChoice
import com.allient.folio.StudyMaterial
import com.allient.folio.StudyPlan
import com.allient.folio.StudyRun
import com.allient.folio.StudyStep
import com.allient.folio.StudyStepKind
import knotes.shared.generated.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** What Today needs from the host. Days are counted from 1970-01-01 in the person's time zone. */
class TodayHost(
    val today: Int,
    val cards: List<CardCount>,
    val length: Int,
    val onLength: (Int) -> Unit,
    /** The session under way, if one was left running or paused. */
    val run: StudyRun?,
    val now: () -> Long,
    val onStart: (List<StudyStep>) -> Unit,
    val onContinue: () -> Unit,
    val onEnd: () -> Unit,
    /** Opens one thing of the plan on its own, without a session. */
    val onOpen: (StudyStep) -> Unit,
    /** Draws a due card of a notebook: its page around the covered part. */
    val cardPreview: @Composable (String, Modifier) -> Unit,
    /** The daily reminder; the row is hidden when null. */
    val reminder: ReminderHost? = null,
    /** The person's own list and whose cards they left out. */
    val choice: StudyChoice = StudyChoice(),
    val onChoice: (StudyChoice) -> Unit = {},
)

/** The daily reminder as the Study screen shows it. Times are minutes since midnight; [at] is null while it is off. */
class ReminderHost(
    val at: Int?,
    /** True when it is on but Android does not let Folio show notifications. */
    val blocked: Boolean,
    val clock24: Boolean,
    val format: (Int) -> String,
    /** Turns it on at a time, or off with null. The host asks for the notification permission. */
    val onChange: (Int?) -> Unit,
    val onOpenSettings: () -> Unit,
)

/** An exam as Today shows it: the folder it belongs to and how many of the folder's cards are remembered. */
private data class Exam(val folder: NoteFolder, val days: Int, val remembered: Int, val total: Int)

/**
 * What to study now, as a short list: tap one thing to open it, or start a timed session that goes through them in order.
 * Folio suggests the list until the person takes something off or adds something; from then on it is theirs. Beside it,
 * which notes the cards come from and how the exams are coming along. There are no streaks and no scores, and a day without study says nothing.
 */
@Composable
internal fun TodayScreen(
    host: TodayHost, notebooks: List<HomeNotebook>, books: List<HomeBook>, folders: List<NoteFolder>,
    /** Draws a book or a note as it lies in the library. */
    thing: @Composable (String, Modifier) -> Unit,
    onExam: (folder: String, day: Int) -> Unit,
    /** The library's own window for a new folder; it gives the id of the folder it made. */
    folderEditor: @Composable (onDone: (String) -> Unit, onDismiss: () -> Unit) -> Unit,
    bottomSpace: Dp,
) {
    val book = books.filter { it.openedAt > 0 && it.progress < .995f && !it.missing }.maxByOrNull { it.openedAt }
    val canvas = notebooks.filter { it.infinite && !it.blank }.maxByOrNull { maxOf(it.openedAt, it.updatedAt) }
    val choice = host.choice
    val asked = host.cards.filter { it.notebookId !in choice.leftOut }
    val own = choice.items
    val planned = if (own == null) StudyPlan.build(host.length, asked,
        book?.let { StudyMaterial(it.id, it.title, it.openedAt, it.page) },
        canvas?.let { StudyMaterial(it.id, it.title, it.openedAt) })
    else StudyPlan.own(host.length, asked, own.mapNotNull { id ->
        books.firstOrNull { it.id == id && !it.missing }?.let { StudyMaterial(id, it.title, it.openedAt, it.page) }
            ?: notebooks.firstOrNull { it.id == id }?.let { StudyMaterial(id, it.title, it.openedAt, kind = if (it.infinite) StudyStepKind.Map else StudyStepKind.Write) }
    }, StudyChoice.CARDS in own)
    // What the list holds, cards too when none is due today.
    val listed = own ?: (if (host.cards.isEmpty()) emptyList() else listOf(StudyChoice.CARDS)) + planned.filter { it.kind != StudyStepKind.Review }.map { it.target }
    fun toggle(id: String) = host.onChoice(choice.toggled(id, listed))
    val run = host.run
    val steps = run?.steps ?: planned
    val exams = folders.mapNotNull { folder ->
        val days = StudyPlan.daysLeft(folder.exam, host.today) ?: return@mapNotNull null
        val inside = folders.withSubfolders(setOf(folder.id))
        val cards = asked.filter { it.folderId in inside }
        Exam(folder, days, cards.sumOf { it.remembered }, cards.sumOf { it.total })
    }.sortedBy { it.days }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var explaining by rememberSaveable { mutableStateOf(false) }

    BoxWithConstraints(Modifier.fillMaxSize().testTag("today")) {
        val wide = maxWidth >= 860.dp
        val pad = if (maxWidth >= 600.dp) 28.dp else 20.dp
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().height(HeaderHeight).padding(horizontal = pad), verticalAlignment = Alignment.CenterVertically) {
                PageMark(Modifier.padding(end = 12.dp))
                PageTitle(stringResource(Res.string.sidebar_today), Modifier.weight(1f))
                HowItWorks("study-how") { explaining = true }
            }
            PageSheet { Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = pad, end = pad, top = if (LocalRail.current) 24.dp else 0.dp, bottom = bottomSpace)) {
            val planPart: @Composable (Modifier) -> Unit = { modifier ->
                Column(modifier) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(if (run != null) Res.string.study_session else if (own == null) Res.string.study_suggested else Res.string.study_my_list), Modifier.weight(1f).semantics { heading() },
                            fontSize = 20.sp, lineHeight = 26.sp, letterSpacing = (-.2).sp, fontWeight = FontWeight.SemiBold, color = FolioColors.Ink)
                        if (run == null && own != null) TextButton({ host.onChoice(choice.copy(items = null)) }, Modifier.heightIn(min = 48.dp).testTag("study-suggest")) { Text(stringResource(Res.string.study_use_suggestions)) }
                    }
                    Plan(host, steps, run, asked.count { it.due > 0 }, onAdd = { choosing = true }, onRemove = { toggle(if (it.kind == StudyStepKind.Review) StudyChoice.CARDS else it.target) }) { step, box ->
                        if (step.kind == StudyStepKind.Review) CardStack(box.width(76.dp).aspectRatio(1.25f)) { host.cardPreview(step.target, Modifier.fillMaxSize()) }
                        else thing(step.target, box.fillMaxHeight().aspectRatio(DESK_ASPECT, matchHeightConstraintsFirst = true))
                    }
                    host.reminder?.let { ReminderRow(it) }
                }
            }
            val examPart: @Composable (Modifier) -> Unit = { modifier ->
                Column(modifier) {
                    Cards(host, thing)
                    Spacer(Modifier.height(32.dp))
                    Heading(stringResource(Res.string.study_exams))
                    exams.forEach { exam -> ExamRow(exam) { editing = exam.folder.id } }
                    TextButton({ editing = "" }, Modifier.offset(x = (-12).dp).heightIn(min = 48.dp).testTag("add-exam")) {
                        LucideGlyph(FolioIcons.Plus, Modifier.size(18.dp), FolioColors.Ink)
                        Text(stringResource(Res.string.study_add_exam), Modifier.padding(start = 10.dp), color = FolioColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
            if (wide) Row(horizontalArrangement = Arrangement.spacedBy(48.dp)) { planPart(Modifier.weight(1.7f).widthIn(max = 640.dp)); examPart(Modifier.weight(1f).widthIn(max = 400.dp)) }
            else { planPart(Modifier.fillMaxWidth()); Spacer(Modifier.height(32.dp)); examPart(Modifier.fillMaxWidth()) }
            } }
        }
    }
    if (choosing) StudyListDialog(notebooks, books, folders, listed, asked.sumOf { it.due }.takeIf { host.cards.isNotEmpty() }, thing, { box -> CardStack(box) { StudyPlan.order(asked).firstOrNull()?.let { host.cardPreview(it.notebookId, Modifier.fillMaxSize()) } } }, ::toggle) { choosing = false }
    if (explaining) StudyGuide { explaining = false }
    editing?.let { id -> ExamDialog(folders, host.cards, folderEditor, id.ifEmpty { null }, host.today, onDismiss = { editing = null }) { folder, day -> onExam(folder, day); editing = null } }
}

@Composable
private fun Heading(text: String) = Text(text, Modifier.padding(bottom = 6.dp).semantics { heading() }, fontSize = 20.sp, lineHeight = 26.sp, letterSpacing = (-.2).sp, fontWeight = FontWeight.SemiBold, color = FolioColors.Ink)

/** The list and, under it, the one button that starts it. A session under way shows where it is and goes on instead. */
@Composable
private fun Plan(host: TodayHost, steps: List<StudyStep>, run: StudyRun?, notesWithCards: Int, onAdd: () -> Unit, onRemove: (StudyStep) -> Unit, thing: @Composable (StudyStep, Modifier) -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = FolioColors.Surface) {
        Column(Modifier.padding(8.dp)) {
            if (steps.isEmpty()) EmptyPlan()
            steps.forEachIndexed { index, step ->
                val now = run?.step == index
                val done = run != null && index < run.step
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (now) FolioColors.Well else Color.Transparent)
                    .clickable(role = Role.Button) { if (now) host.onContinue() else host.onOpen(step) }.heightIn(min = 92.dp).padding(horizontal = 12.dp, vertical = 10.dp).testTag("study-step-$index"),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(76.dp, 72.dp).graphicsLayer { alpha = if (done) .45f else 1f }, contentAlignment = Alignment.Center) { thing(step, Modifier) }
                    Column(Modifier.padding(horizontal = 16.dp).weight(1f)) {
                        Text(stepTitle(step), fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, color = if (done) FolioColors.Muted else FolioColors.Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val minutes = pluralStringResource(Res.plurals.study_minutes, step.minutes, step.minutes)
                        Text(when {
                            now -> stringResource(Res.string.study_now) + " · " + minutes
                            step.kind == StudyStepKind.Review && run == null && notesWithCards > 1 -> pluralStringResource(Res.plurals.study_from_notes, notesWithCards, notesWithCards) + " · " + minutes
                            step.kind == StudyStepKind.Read && step.detail > 0 -> stringResource(Res.string.home_page_chip, step.detail) + " · " + minutes
                            else -> minutes
                        }, Modifier.padding(top = 3.dp), fontSize = 15.sp, lineHeight = 20.sp, color = FolioColors.Muted, maxLines = 2)
                    }
                    if (run != null) LucideGlyph(if (done) FolioIcons.Check else FolioIcons.Right, Modifier.padding(end = 8.dp).size(20.dp), FolioColors.Muted)
                    else {
                        val remove = stringResource(Res.string.study_remove, stepTitle(step))
                        IconButton({ onRemove(step) }, Modifier.size(48.dp).testTag("study-remove-$index").semantics { contentDescription = remove }) { LucideGlyph(FolioIcons.Close, Modifier.size(19.dp), FolioColors.Muted) }
                    }
                }
            }
            if (run == null) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onAdd).heightIn(min = 56.dp).padding(horizontal = 12.dp).testTag("study-add"), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(76.dp), contentAlignment = Alignment.Center) { LucideGlyph(FolioIcons.Plus, Modifier.size(21.dp), FolioColors.Sage) }
                Text(stringResource(Res.string.study_add), Modifier.padding(horizontal = 16.dp), fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, color = FolioColors.Sage)
            }
            if (steps.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (run != null) TextButton(host.onEnd, Modifier.height(54.dp).testTag("today-end")) { Text(stringResource(Res.string.study_end), color = FolioColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.Medium) }
                else LengthMenu(host.length, host.onLength)
                Button({ if (run != null) host.onContinue() else host.onStart(steps) }, Modifier.height(54.dp).weight(1f).testTag("study-start"), shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = FolioColors.SageStrong, contentColor = FolioColors.OnAccent)) {
                    Text(stringResource(if (run != null) Res.string.study_continue else Res.string.study_start), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
    }
}

/** One quiet line under the plan: whether Folio says once a day that cards are due. Tap to turn it on, change its time or turn it off. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReminderRow(host: ReminderHost) {
    var open by rememberSaveable { mutableStateOf(false) }
    val name = stringResource(Res.string.study_reminder)
    Row(Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(FolioColors.Surface).clickable(role = Role.Button) { open = true }.heightIn(min = 56.dp).padding(horizontal = 20.dp).testTag("study-reminder"),
        verticalAlignment = Alignment.CenterVertically) {
        LucideGlyph(FolioIcons.Bell, Modifier.size(20.dp), FolioColors.Ink)
        Text(name, Modifier.padding(start = 12.dp).weight(1f), fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, color = FolioColors.Ink)
        Text(host.at?.let { stringResource(Res.string.study_reminder_at, host.format(it)) } ?: stringResource(Res.string.study_reminder_off), fontSize = 15.sp, lineHeight = 20.sp, color = FolioColors.Muted)
    }
    if (host.blocked) Column(Modifier.padding(horizontal = 12.dp)) {
        Text(stringResource(Res.string.study_reminder_blocked), color = FolioColors.Danger, fontSize = 14.sp, lineHeight = 20.sp)
        TextButton(host.onOpenSettings, Modifier.offset(x = (-12).dp).heightIn(min = 48.dp).testTag("study-reminder-settings")) { Text(stringResource(Res.string.study_reminder_allow), color = FolioColors.Ink) }
    }
    if (open) {
        val start = host.at ?: com.allient.folio.DailyTime.DEFAULT
        val state = rememberTimePickerState(start / 60, start % 60, host.clock24)
        AlertDialog({ open = false }, title = { Text(name) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(Res.string.study_reminder_text), color = FolioColors.Muted, fontSize = 15.sp, lineHeight = 21.sp)
                TimePicker(state, Modifier.padding(top = 20.dp))
            }
        }, confirmButton = { TextButton({ open = false; host.onChange(state.hour * 60 + state.minute) }, Modifier.testTag("study-reminder-save")) {
            Text(stringResource(if (host.at == null) Res.string.study_reminder_on else Res.string.study_reminder_save)) }
        }, dismissButton = {
            if (host.at != null) TextButton({ open = false; host.onChange(null) }, Modifier.testTag("study-reminder-off")) { Text(stringResource(Res.string.study_reminder_turn_off), color = FolioColors.Danger) }
            TextButton({ open = false }) { Text(stringResource(Res.string.home_cancel)) }
        })
    }
}

@Composable
private fun LengthMenu(length: Int, onLength: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val label = stringResource(Res.string.study_length)
    Box {
        TextButton({ open = true }, Modifier.height(54.dp).testTag("study-length").semantics { contentDescription = label }, contentPadding = PaddingValues(horizontal = 14.dp)) {
            LucideGlyph(FolioIcons.Timer, Modifier.size(20.dp), FolioColors.Ink)
            Text(pluralStringResource(Res.plurals.study_minutes, length, length), Modifier.padding(start = 9.dp), color = FolioColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            LucideGlyph(FolioIcons.Down, Modifier.padding(start = 6.dp).size(16.dp), FolioColors.Ink)
        }
        DropdownMenu(open, { open = false }) {
            StudyPlan.lengths.forEach { minutes ->
                DropdownMenuItem(text = { Text(pluralStringResource(Res.plurals.study_minutes, minutes, minutes)) }, onClick = { open = false; onLength(minutes) }, modifier = Modifier.testTag("study-length-$minutes"),
                    trailingIcon = { if (minutes == length) LucideGlyph(FolioIcons.Check, Modifier.size(18.dp), FolioColors.Sage) })
            }
        }
    }
}

/** What a step says about itself: its title, and the page it goes on from. */
@Composable
private fun stepTitle(step: StudyStep): String = when (step.kind) {
    StudyStepKind.Review -> pluralStringResource(Res.plurals.study_review_cards, step.detail, step.detail)
    StudyStepKind.Read -> stringResource(Res.string.study_read, step.title)
    StudyStepKind.Map, StudyStepKind.Write -> stringResource(Res.string.study_map, step.title)
}

/** A few cards on top of each other; the top one shows a real card. */
@Composable
internal fun CardStack(modifier: Modifier, top: @Composable () -> Unit) = Box(modifier.padding(top = 8.dp, end = 8.dp)) {
    val shape = RoundedCornerShape(7.dp)
    Box(Modifier.fillMaxSize().offset(8.dp, (-8).dp).background(FolioColors.Page, shape).border(1.dp, DeskPageEdge, shape))
    Box(Modifier.fillMaxSize().offset(4.dp, (-4).dp).background(FolioColors.Page, shape).border(1.dp, DeskPageEdge, shape))
    Surface(Modifier.fillMaxSize(), shape = shape, color = FolioColors.Page, shadowElevation = 6.dp) { top() }
}

@Composable
private fun EmptyPlan() = Column(Modifier.fillMaxWidth().widthIn(max = 520.dp).padding(horizontal = 14.dp, vertical = 16.dp)) {
    CardStack(Modifier.size(150.dp, 108.dp)) {
        Box(Modifier.fillMaxSize().padding(14.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
                Box(Modifier.fillMaxWidth(.8f).height(5.dp).background(DeskPageEdge, RoundedCornerShape(3.dp)))
                Box(Modifier.fillMaxWidth(.55f).height(18.dp).background(FolioColors.Marker, RoundedCornerShape(3.dp)))
                Box(Modifier.fillMaxWidth(.65f).height(5.dp).background(DeskPageEdge, RoundedCornerShape(3.dp)))
            }
        }
    }
    Text(stringResource(Res.string.study_empty_title), Modifier.padding(top = 22.dp), fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold, color = FolioColors.Ink)
    Text(stringResource(Res.string.study_empty_text), Modifier.padding(top = 6.dp), fontSize = 15.sp, lineHeight = 22.sp, color = FolioColors.Muted)
}

@Composable
private fun ExamRow(exam: Exam, onEdit: () -> Unit) {
    val cloth = BookCloth.of(exam.folder.color)
    val label = stringResource(Res.string.study_exam_edit, exam.folder.name)
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = label, role = Role.Button, onClick = onEdit).padding(vertical = 10.dp).testTag("exam-${exam.folder.id}")) {
        ClothSwatch(cloth, Modifier.padding(top = 2.dp))
        Column(Modifier.padding(start = 18.dp).weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(exam.folder.name, Modifier.weight(1f), fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, color = FolioColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(examDays(exam.days),
                    fontSize = 15.sp, lineHeight = 20.sp, color = FolioColors.Ink)
            }
            val part = StudyPlan.progress(exam.remembered, exam.total)
            Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(FolioColors.Well)) {
                if (part > 0f) Box(Modifier.fillMaxHeight().fillMaxWidth(part).background(cloth, RoundedCornerShape(3.dp)))
            }
            Text(if (exam.total == 0) stringResource(Res.string.study_no_cards_yet) else stringResource(Res.string.study_remembered, exam.remembered, exam.total), Modifier.padding(top = 7.dp),
                fontSize = 13.sp, lineHeight = 17.sp, color = FolioColors.Muted)
        }
    }
}

/** The folders to give an exam day, as they lie in one another, each with how many cards are in it. A new one can be made here and is the chosen one. */
@Composable
private fun ExamFolders(
    folders: List<NoteFolder>, cards: List<CardCount>, today: Int, folderEditor: @Composable ((String) -> Unit, () -> Unit) -> Unit,
    onChoose: (String) -> Unit, onDismiss: () -> Unit,
) = HomeWindow(stringResource(Res.string.study_exam_which), "exam-folders", onDismiss) {
    var folded by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var making by rememberSaveable { mutableStateOf(false) }
    val tree = folders.folderTree()
    val nested = tree.any { it.second > 0 }
    if (folders.isEmpty()) Text(stringResource(Res.string.study_exam_no_folders), Modifier.padding(horizontal = 24.dp, vertical = 8.dp), fontSize = 15.sp, lineHeight = 22.sp, color = FolioColors.Muted)
    LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), contentPadding = PaddingValues(horizontal = 12.dp)) {
        items(tree.unfolded(folded.toSet()), key = { it.folder.id }) { (folder, depth, holds) ->
            val count = cards.filter { it.folderId in folders.withSubfolders(setOf(folder.id)) }.sumOf { it.total }
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button) { onChoose(folder.id) }.testTag("exam-folder-${folder.id}"), verticalAlignment = Alignment.CenterVertically) {
                // A thin line under the arrow of each folder this one lies in.
                repeat(minOf(depth, DEEPEST)) { Box(Modifier.width(28.dp).fillMaxHeight(), contentAlignment = Alignment.CenterEnd) { Box(Modifier.width(1.dp).fillMaxHeight().background(FolioColors.Hairline)) } }
                if (nested) Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    if (holds) {
                        val closed = folder.id in folded
                        val label = if (closed) stringResource(Res.string.home_unfold, folders.count { folders.parentOf(it) == folder.id }) else stringResource(Res.string.home_fold)
                        IconButton({ folded = if (closed) folded - folder.id else folded + folder.id }, Modifier.size(48.dp).testTag("exam-fold-${folder.id}").semantics { contentDescription = label }) {
                            LucideGlyph(if (closed) FolioIcons.Right else FolioIcons.Down, Modifier.size(18.dp), FolioColors.Muted)
                        }
                    }
                } else Spacer(Modifier.width(12.dp))
                FolderArtwork(folder.color, folder.style.takeIf { it != "mosaic" } ?: "classic", Modifier.size(46.dp, 37.dp))
                Column(Modifier.padding(horizontal = 14.dp, vertical = 11.dp).weight(1f)) {
                    Text(folder.name, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, color = FolioColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (count == 0) stringResource(Res.string.study_no_cards) else pluralStringResource(Res.plurals.study_cards_count, count, count), fontSize = 14.sp, lineHeight = 19.sp, color = FolioColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                StudyPlan.daysLeft(folder.exam, today)?.let { Text(examDays(it), Modifier.padding(end = 12.dp), fontSize = 14.sp, lineHeight = 19.sp, color = FolioColors.Muted) }
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 14.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button) { making = true }.heightIn(min = 56.dp).padding(horizontal = 14.dp).testTag("exam-new-folder"), verticalAlignment = Alignment.CenterVertically) {
        LucideGlyph(FolioIcons.Plus, Modifier.size(20.dp), FolioColors.Sage)
        Text(stringResource(Res.string.home_new_folder), Modifier.padding(start = 14.dp), fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, color = FolioColors.Sage)
    }
    if (making) folderEditor({ making = false; onChoose(it) }) { making = false }
}

/** Folders deeper than this are not moved further in, so their names keep their room. */
private const val DEEPEST = 4

@Composable
private fun examDays(days: Int): String = when (days) { 0 -> stringResource(Res.string.study_exam_today); 1 -> stringResource(Res.string.study_exam_tomorrow); else -> pluralStringResource(Res.plurals.study_exam_days, days, days) }

/** Gives a folder its exam day, changes it or takes it away. A new exam picks its folder first; days that are over cannot be chosen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExamDialog(folders: List<NoteFolder>, cards: List<CardCount>, folderEditor: @Composable ((String) -> Unit, () -> Unit) -> Unit, folderId: String?, today: Int, onDismiss: () -> Unit, onSave: (String, Int) -> Unit) {
    var chosen by rememberSaveable { mutableStateOf(folderId) }
    val folder = folders.firstOrNull { it.id == chosen }
    if (folder == null) {
        ExamFolders(folders, cards, today, folderEditor, { chosen = it }, onDismiss)
        return
    }
    // The picker works in UTC midnights, so a day is a day whatever the time zone.
    val state = rememberDatePickerState(initialSelectedDateMillis = (if (folder.exam >= today) folder.exam else today + 14) * DAY,
        selectableDates = object : SelectableDates { override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis >= today * DAY })
    DatePickerDialog(onDismiss, confirmButton = {
        TextButton({ state.selectedDateMillis?.let { onSave(folder.id, (it / DAY).toInt()) } }, enabled = state.selectedDateMillis != null, modifier = Modifier.testTag("exam-save")) { Text(stringResource(Res.string.study_exam_save)) }
    }, dismissButton = {
        Row {
            if (folder.exam > 0) TextButton({ onSave(folder.id, 0) }, Modifier.testTag("exam-remove")) { Text(stringResource(Res.string.study_exam_remove), color = FolioColors.Danger) }
            TextButton(onDismiss) { Text(stringResource(Res.string.home_cancel)) }
        }
    }) { DatePicker(state, title = { Text(folder.name, Modifier.padding(start = 24.dp, top = 20.dp), fontWeight = FontWeight.SemiBold) }) }
}

private const val DAY = 86_400_000L
