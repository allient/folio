package com.allient.folio.home

import com.allient.folio.DropdownMenu
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.allient.folio.CalendarDays
import com.allient.folio.DayHours
import com.allient.folio.CalendarEvent
import com.allient.folio.CalendarNotes
import com.allient.folio.DayBook
import com.allient.folio.DayNote
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MapPin
import com.allient.folio.DayPage
import com.allient.folio.HourSquares
import com.allient.folio.MonthSquares
import com.allient.folio.OutsideCalendar
import com.allient.folio.OutsideLine
import com.allient.folio.HourMarks
import com.allient.folio.TypedTime
import com.allient.folio.FolioColors
import com.allient.folio.FolioIcons
import com.allient.folio.LucideGlyph
import knotes.shared.generated.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch

/** Dates and times in the person's language, from the platform. Months count from 1, weekdays from Monday (0). */
class CalendarWords(
    val firstWeekday: Int,
    val clock24: Boolean,
    val month: (Int) -> String,
    /** Two or three letters. */
    val weekday: (Int) -> String,
    /** The whole name. */
    val weekdayName: (Int) -> String,
    /** "January 2027" in the language's own order. */
    val monthYear: (year: Int, month: Int) -> String,
    /** "Friday, 1 January". */
    val fullDay: (Int) -> String,
    /** "1 Jan 2027". */
    val shortDay: (Int) -> String,
    /** Minutes since midnight as a time. */
    val time: (Int) -> String,
)

/** What the calendar needs from the host. Days are counted from 1970-01-01 in the person's time zone. */
class CalendarHost(
    val today: Int,
    val events: List<CalendarEvent>,
    val pages: Map<Int, List<DayPage>>,
    val words: CalendarWords,
    val onSave: (CalendarEvent) -> Unit,
    val onDelete: (String) -> Unit,
    /** Saves an event dragged from one day to another, or to another hour, with what is written on it (the ids of [ink], or null where it is not seen), and gives the way back. */
    val onMove: (before: CalendarEvent, after: CalendarEvent, from: Int, to: Int, ink: Set<String>?) -> (() -> Unit) = { before, after, _, _, _ -> onSave(after); { onSave(before) } },
    /** Opens the day's own page to write on, and makes it when there is none. */
    val onWrite: (Int) -> Unit,
    val onOpenPage: (DayPage) -> Unit,
    val pagePreview: @Composable (DayPage, Modifier) -> Unit,
    /** True when an event should remind the person but Android does not let Folio show notifications. */
    val blocked: Boolean = false,
    val onOpenSettings: () -> Unit = {},
    /** The day a reminder was tapped for, until it is shown. */
    val asked: Int? = null,
    val onAskedShown: () -> Unit = {},
    /** The notes worked on and the books read each day, the last one first. */
    val notes: Map<Int, List<DayNote>> = emptyMap(),
    val books: Map<Int, List<DayBook>> = emptyMap(),
    val onOpenBook: (String) -> Unit = {},
    /** The time of day of an instant. */
    val clock: (Long) -> String = { "" },
    /** The day's page to write on in place, or null where that is not possible: then it opens. Used only with enough room. */
    val memo: (@Composable (day: Int, Modifier) -> Unit)? = null,
    /** The squares of the month for the pen, over the month itself, or null where there is no pen. It also takes the fingers there: a tap gives its day, a pull to a side turns the month. */
    val monthPen: (@Composable (MonthSquares, day: Int, Modifier, onDay: (Int) -> Unit, onTurn: (Int) -> Unit) -> Unit)? = null,
    /** The hours of some days for the pen, or null where there is no pen: its content is what stands there, with the ink put in where it says; it is told what is written there. A dot of the pen gives how far across it is and its minute. */
    val hourPen: (@Composable (HourSquares, hour: Dp, day: Int, Modifier, onTap: (x: Float, minute: Int) -> Unit, content: @Composable (ink: @Composable () -> Unit, marks: HourMarks) -> Unit) -> Unit)? = null,
    /** The days written on by hand, on their square of the month and on their hours. */
    val onMonth: Set<Int> = emptySet(),
    val onHours: Set<Int> = emptySet(),
    /** The pen, the eraser and Undo, for a view without the bar of the memo: only while there is something [written] to use them on. */
    val penTools: (@Composable (day: Int, written: Boolean) -> Unit)? = null,
    /** What is written by hand at an hour, or null where nothing is. */
    val written: ((day: Int, minute: Int) -> HandWritten?)? = null,
    /** Calendars from outside Folio, or null where there are none to be had. */
    val outside: OutsideHost? = null,
    /** The weekday the person begins the week on, from Monday (0), or [WEEK_OF_DEVICE]. */
    val weekStart: Int = WEEK_OF_DEVICE,
    val onWeekStart: (Int) -> Unit = {},
    /** The minutes of local time since 1970 of an instant. */
    val minuteOf: (Long) -> Long = { it / 60_000 },
)

/** Writing on the hours, which begins at [minute]. [read] gives null when its language is not on the device, which is downloaded only when asked to, and "" when no words were found. */
class HandWritten(val minute: Int, val read: suspend (download: Boolean) -> String?)

/** The week begins where the device's region begins it. */
const val WEEK_OF_DEVICE = -1

private enum class CalendarView(val id: String) { Year("year"), Month("month"), Week("week"), Day("day") }

/** An event, one of another calendar ([outside]) or the exam of a folder on one day. */
internal class DayLine(val title: String, val event: CalendarEvent?, val outside: OutsideLine? = null, val calendar: OutsideCalendar? = null, val onOpen: (() -> Unit)? = null) {
    val minute get() = event?.minute ?: outside?.minute ?: -1
}

/**
 * The calendar: a year, which leads to a month, and the month with one of its days: what happens, what is to do and what was
 * done there, and its page to write on, a page like any other of a notebook. A week and a day show the same by hours.
 */
@Composable
internal fun CalendarScreen(host: CalendarHost, folders: List<NoteFolder>, bottomSpace: Dp, newEvent: Boolean = false, onNewEventShown: () -> Unit = {}, onExam: (Map<String, Int>) -> Unit = {}) {
    val panel = rememberSaveable(saver = PanelState.Saver) { PanelState() }
    var viewId by rememberSaveable { mutableStateOf(CalendarView.Month.id) }
    var day by rememberSaveable { mutableStateOf(host.today) }
    // An event being made ("new") or changed (its id).
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    // The hour a new event was asked for at, or -1.
    var hour by rememberSaveable { mutableStateOf(-1) }
    // Where it was tapped: what is written there is its name.
    var tapped by rememberSaveable { mutableStateOf(-1) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var calendars by rememberSaveable { mutableStateOf(false) }
    var looking by remember { mutableStateOf<DayLine?>(null) }
    host.outside?.let { LaunchedEffect(it.visit) { it.onSeen() } }
    val view = CalendarView.entries.firstOrNull { it.id == viewId } ?: CalendarView.Month
    LaunchedEffect(host.asked) { host.asked?.let { day = it; viewId = CalendarView.Month.id; host.onAskedShown() } }
    LaunchedEffect(newEvent) { if (newEvent) { editing = "new"; onNewEventShown() } }
    val words = host.words
    val date = CalendarDays.date(day)
    val exams = remember(folders) { folders.filter { it.exam > 0 && it.deletedAt == 0L } }
    val examName: @Composable (NoteFolder) -> String = { stringResource(Res.string.calendar_exam, it.name) }
    val linesOf: @Composable (Int) -> List<DayLine> = { on -> exams.filter { it.exam == on }.map { DayLine(examName(it), null) } + remember(host.events, on, host.outside) {
        val outside = host.outside?.days?.get(on).orEmpty().map { line -> val calendar = host.outside?.calendar(line.event.calendar); DayLine(line.event.title.ifBlank { calendar?.name.orEmpty() }, null, line, calendar) }
        val mine = CalendarNotes.on(host.events, on).filter { !it.done }.map { DayLine(it.title, it) }
        if (outside.isEmpty()) mine else (mine + outside.map { DayLine(it.title, null, it.outside, it.calendar) { looking = it } }).sortedBy { it.minute }
    } }
    // What was just changed or deleted can be taken back for some seconds.
    val said = remember { SnackbarHostState() }; val scope = rememberCoroutineScope(); val undo = stringResource(Res.string.calendar_undo)
    fun say(message: suspend () -> String, back: () -> Unit) { scope.launch { said.currentSnackbarData?.dismiss(); if (said.showSnackbar(message(), undo, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) back() } }
    fun shift(event: CalendarEvent, to: Int, minute: Int, ink: Set<String>?) {
        val single = event.repeat.isEmpty()
        val back = host.onMove(event, event.copy(day = if (single) to else event.day, minute = minute), if (single) event.day else to, to, ink)
        say({ getString(Res.string.calendar_moved, (if (single && to != event.day) host.words.fullDay(to) + ", " else "") + host.words.time(minute)) }, back)
    }
    fun move(by: Int) {
        val to = when (view) { CalendarView.Year -> CalendarDays.plusMonths(day, by * 12); CalendarView.Month -> CalendarDays.plusMonths(day, by); CalendarView.Week -> day + by * 7; CalendarView.Day -> day + by }
        if (to in CalendarDays.RANGE) day = to
    }
    fun open(on: Int, closer: CalendarView) { if (on in CalendarDays.RANGE) { day = on; viewId = closer.id } }

    BoxWithConstraints(Modifier.fillMaxSize().testTag("calendar")) {
        val wide = maxWidth >= 600.dp
        val pad = if (maxWidth >= 600.dp) 28.dp else 16.dp
        // Room for the month, the day's list and a memo at once: a tablet either way up. A phone opens the page instead.
        val inPlace = host.memo != null && maxWidth >= 600.dp && maxHeight >= if (maxWidth >= 840.dp) 480.dp else 900.dp
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().height(HeaderHeight).padding(start = pad, end = pad - 8.dp), verticalAlignment = Alignment.CenterVertically) {
                PageMark(Modifier.padding(end = 12.dp))
                PageTitle(stringResource(Res.string.nav_calendar), Modifier.weight(1f))
                if (wide) ViewTabs(view) { viewId = it }
                if (host.outside != null) HomeIconButton(Symbol.Gear, stringResource(Res.string.calendars_title), false, { calendars = true }, tag = "calendar-calendars")
            }
            PageSheet {
                if (!wide) ViewTabs(view, Modifier.padding(horizontal = pad - 14.dp)) { viewId = it }
                Row(Modifier.fillMaxWidth().padding(start = pad, end = pad - 12.dp, top = if (wide) 8.dp else 0.dp).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                    val heading = when (view) { CalendarView.Year -> date.year.toString(); CalendarView.Day -> words.fullDay(day)
                        // Beside the pen's tools there is room for the year only where it says something.
                        CalendarView.Week -> if (date.year == CalendarDays.date(host.today).year) words.month(date.month) else words.monthYear(date.year, date.month)
                        else -> words.monthYear(date.year, date.month) }
                    // A tap on the date goes to any other.
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.offset(x = (-10).dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClickLabel = stringResource(Res.string.calendar_choose)) { choosing = true }.heightIn(min = 48.dp).padding(horizontal = 10.dp).testTag("calendar-choose"), verticalAlignment = Alignment.CenterVertically) {
                            Text(heading, Modifier.weight(1f, fill = false).semantics { heading() }.testTag("calendar-heading"), fontSize = if (wide) 22.sp else 18.sp, lineHeight = if (wide) 28.sp else 24.sp, letterSpacing = (-.2).sp,
                                fontWeight = FontWeight.SemiBold, color = FolioColors.Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            LucideGlyph(FolioIcons.Down, Modifier.padding(start = 6.dp).size(16.dp), FolioColors.Muted)
                        }
                    }
                    val here = when (view) {
                        CalendarView.Day -> day == host.today
                        CalendarView.Week -> CalendarDays.weekStart(day, words.firstWeekday) == CalendarDays.weekStart(host.today, words.firstWeekday)
                        else -> CalendarDays.date(host.today).let { it.year == date.year && (view == CalendarView.Year || it.month == date.month) }
                    }
                    if (!here) TextButton({ day = host.today }, Modifier.heightIn(min = 48.dp).testTag("calendar-today")) { Text(stringResource(Res.string.calendar_today)) }
                    if (view == CalendarView.Week && inPlace) CalendarDays.weekStart(day, words.firstWeekday).let { first -> host.penTools?.invoke(day, (first..first + 6).any { it in host.onHours }) }
                    // Every memo of the year is a page of one notebook: it opens where the chosen day is, or at the last one before it.
                    val memos = remember(host.pages, date.year) { host.pages.filterKeys { CalendarDays.date(it).year == date.year }.mapNotNull { (on, pages) -> pages.firstOrNull { it.own }?.let { on to it } }.sortedBy { it.first } }
                    if (memos.isNotEmpty()) HomeIconButton(Symbol.NewNotebook, stringResource(Res.string.calendar_year_memos, date.year.toString()), false, { host.onOpenPage((memos.lastOrNull { it.first <= day } ?: memos.first()).second) }, tag = "calendar-year-memos")
                    HomeIconButton(Symbol.ChevronLeft, stringResource(Res.string.calendar_previous), false, { move(-1) }, tag = "calendar-previous")
                    HomeIconButton(Symbol.ChevronRight, stringResource(Res.string.calendar_next), false, { move(1) }, tag = "calendar-next")
                }
                val turn by rememberUpdatedState(::move)
                Box(Modifier.weight(1f).fillMaxWidth().pointerInput(Unit) {
                    var pulled = 0f
                    detectHorizontalDragGestures(onDragStart = { pulled = 0f }, onDragEnd = { if (pulled > 56.dp.toPx()) turn(-1) else if (pulled < -56.dp.toPx()) turn(1) }) { _, by -> pulled += by }
                }) {
                    when (view) {
                        CalendarView.Year -> YearView(host, date.year, pad, bottomSpace, exams) { open(it, CalendarView.Month) }
                        CalendarView.Month -> MonthView(host, day, pad, bottomSpace, inPlace, linesOf, onEvent = { editing = it.id }, onAdd = { editing = "new" }, state = panel, onTurn = ::move) { open(it, CalendarView.Month) }
                        CalendarView.Week, CalendarView.Day -> key(view) {
                            val hours: @Composable (Modifier) -> Unit = { HoursView(host, if (view == CalendarView.Day) listOf(day) else CalendarDays.weekStart(day, words.firstWeekday).let { first -> (first..first + 6).toList() }, linesOf, inPlace, it,
                                onEvent = { event -> editing = event.id }, onAdd = { on, at -> day = on; hour = host.written?.invoke(on, at)?.minute ?: if (at < 0) at else at / 30 * 30; tapped = at; editing = "new" }, onMove = ::shift) { on -> open(on, CalendarView.Day) } }
                            DayByHours(host, day, view == CalendarView.Day, pad, bottomSpace, inPlace, { DayPanel(host, day, linesOf(day), true, { event -> editing = event.id }, { editing = "new" }, panel, it) }, hours)
                        }
                    }
                }
            }
        }
        SnackbarHost(said, Modifier.align(Alignment.BottomCenter).padding(bottom = (bottomSpace - 16.dp).coerceAtLeast(0.dp)).widthIn(max = 560.dp).testTag("calendar-said"))
    }
    host.outside?.let { if (calendars) OutsideCalendarsWindow(it, host) { calendars = false } }
    looking?.let { line -> OutsideWindow(line, day, words, { ExamSetting(folders, day, words) { folder, on -> onExam(mapOf(folder to if (on) day else 0)) } }) { looking = null } }
    if (choosing) DayPicker(day, { choosing = false }) { open(it, view); choosing = false }
    editing?.let { id ->
        val event = host.events.firstOrNull { it.id == id }
        if (event != null || id == "new") EventDialog(event, day, hour, remember(id, day, tapped) { if (id == "new" && hour >= 0) host.written?.invoke(day, tapped)?.read else null }, words, folders, onDismiss = { editing = null; hour = -1 }, onDelete = { host.onDelete(it); editing = null; event?.let { gone -> say({ getString(Res.string.calendar_deleted, gone.title) }) { host.onSave(gone) } } }) { saved, exams -> host.onSave(saved); if (exams.isNotEmpty()) onExam(exams); editing = null; hour = -1 }
        else LaunchedEffect(id) { editing = null }
    }
}

@Composable
private fun ViewTabs(view: CalendarView, modifier: Modifier = Modifier, onView: (String) -> Unit) = FilterTabs(listOf(
    CalendarView.Year.id to stringResource(Res.string.calendar_year), CalendarView.Month.id to stringResource(Res.string.calendar_month),
    CalendarView.Week.id to stringResource(Res.string.calendar_week), CalendarView.Day.id to stringResource(Res.string.calendar_day)), view.id, onView, modifier)

/** The day's number; today's stands on the marker, which always means "you are here", and the [chosen] one on the accent, as in Material's date picker. */
@Composable
internal fun DayNumber(day: Int, today: Boolean, faint: Boolean, size: Dp = 28.dp, chosen: Boolean = false) {
    val accent = MaterialTheme.colorScheme.primary
    Box(Modifier.size(size).then(if (today) Modifier.background(FolioColors.Marker, CircleShape) else if (chosen) Modifier.background(accent, CircleShape) else Modifier)
        .then(if (today && chosen) Modifier.border(2.dp, accent, CircleShape) else Modifier), contentAlignment = Alignment.Center) {
        Text(CalendarDays.date(day).day.toString(), fontSize = (size.value * .5f).sp, lineHeight = (size.value * .7f).sp, fontWeight = if (today || chosen) FontWeight.Bold else FontWeight.Medium,
            color = if (today) FolioColors.OnMarker else if (chosen) MaterialTheme.colorScheme.onPrimary else if (faint) FolioColors.Muted.copy(alpha = .6f) else FolioColors.Ink)
    }
}

/** The one sign of a day with something written, worked on or read: a short stroke under its number. The day itself says what. Its room is always kept. */
@Composable
private fun DayStroke(on: Boolean, faint: Boolean) =
    Box(Modifier.padding(top = 2.dp).size(10.dp, 3.dp).then(if (on) Modifier.background(LocalHomeStyle.current.accent.copy(alpha = if (faint) .4f else 1f), CircleShape) else Modifier))

/** The corners of one item of a group, as Material's lists: round where the group ends, small between its items. */
private fun grouped(index: Int, count: Int): RoundedCornerShape {
    val top = if (index == 0) 20.dp else 5.dp; val bottom = if (index == count - 1) 20.dp else 5.dp
    return RoundedCornerShape(top, top, bottom, bottom)
}

@Composable
private fun WeekdayRow(words: CalendarWords, size: Int = 13) = Row(Modifier.fillMaxWidth().clearAndSetSemantics { }) {
    repeat(7) { Text(words.weekday((words.firstWeekday + it) % 7), Modifier.weight(1f), fontSize = size.sp, lineHeight = (size + 5).sp, fontWeight = FontWeight.Medium, color = FolioColors.Muted, textAlign = TextAlign.Center, maxLines = 1) }
}

@Composable
private fun YearView(host: CalendarHost, year: Int, pad: Dp, bottomSpace: Dp, exams: List<NoteFolder>, onMonth: (Int) -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val columns = if (maxWidth >= 900.dp) 4 else if (maxWidth >= 560.dp) 3 else 2
    val busy = remember(host.events, host.pages, host.onMonth, host.onHours, exams, year) {
        val first = CalendarDays.of(year, 1, 1); val last = CalendarDays.of(year, 12, 31)
        // One pass over what happens in the year, never a look at every event for every day.
        HashSet<Int>().apply {
            (host.onMonth + host.onHours).filterTo(this) { it in first..last }
            host.pages.forEach { (day, pages) -> if (day in first..last && pages.any { it.written || !it.own }) add(day) }
            exams.forEach { add(it.exam) }
            host.events.filter { !it.done }.forEach { event -> var on = event.next(first); while (on != null && on <= last) { add(on); on = event.next(on + 1) } }
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = pad, end = pad, top = 8.dp, bottom = bottomSpace + 56.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        (1..12).chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { month ->
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(FolioColors.Surface).clickable(role = Role.Button) { onMonth(CalendarDays.of(year, month, 1)) }.padding(12.dp).testTag("calendar-month-$month")) {
                        Text(host.words.month(month), Modifier.padding(bottom = 6.dp), fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, color = FolioColors.Ink, maxLines = 1)
                        CalendarDays.monthGrid(year, month, host.words.firstWeekday).forEach { week ->
                            Row(Modifier.fillMaxWidth().height(20.dp).clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically) {
                                week.forEach { day ->
                                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                        val date = CalendarDays.date(day)
                                        if (date.month == month) {
                                            val today = day == host.today
                                            Box(Modifier.size(19.dp).background(if (today) FolioColors.Marker else if (day in busy) LocalHomeStyle.current.soft else Color.Transparent, CircleShape), contentAlignment = Alignment.Center) {
                                                Text(date.day.toString(), fontSize = 10.sp, lineHeight = 13.sp, fontWeight = if (today || day in busy) FontWeight.Bold else FontWeight.Normal,
                                                    color = if (today) FolioColors.OnMarker else if (day in busy) LocalHomeStyle.current.title else FolioColors.Ink)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** What a day holds, said in one line for a screen reader. */
@Composable
private fun dayLabel(host: CalendarHost, day: Int, lines: List<DayLine>, written: Boolean): String =
    (listOf(host.words.fullDay(day)) + lines.map { it.title } + listOfNotNull(stringResource(Res.string.calendar_written).takeIf { written }) +
        listOfNotNull(host.notes[day]?.let { stringResource(Res.string.calendar_notes) + ": " + it.size }, host.books[day]?.let { stringResource(Res.string.calendar_books) + ": " + it.size })).joinToString(", ")

/** Whether anything was written, worked on or read on [day]. */
private fun CalendarHost.used(day: Int) = written(day) || day in onHours || !notes[day].isNullOrEmpty() || !books[day].isNullOrEmpty()

private fun CalendarHost.written(day: Int) = pages[day].orEmpty().any { it.written || !it.own }

/** The month, and what is on the chosen day under it or, with room, beside it. */
@Composable
private fun MonthView(host: CalendarHost, day: Int, pad: Dp, bottomSpace: Dp, inPlace: Boolean, linesOf: @Composable (Int) -> List<DayLine>, onEvent: (CalendarEvent) -> Unit, onAdd: () -> Unit, state: PanelState, onTurn: (Int) -> Unit, onDay: (Int) -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val beside = maxWidth >= 840.dp
    val side = if (maxWidth >= 600.dp) pad else 8.dp
    val room = maxHeight - bottomSpace - 28.dp
    val titles = maxWidth / 7 >= 72.dp
    val keyboard = with(LocalDensity.current) { WindowInsets.ime.getBottom(this).toDp() }
    val memo = host.memo?.takeIf { inPlace }; val wide = maxWidth
    val panel: @Composable (Modifier) -> Unit = { DayPanel(host, day, linesOf(day), memo != null, onEvent, onAdd, state, it) }
    val heading: @Composable () -> Unit = { Text(host.words.fullDay(day), Modifier.padding(top = 12.dp, bottom = 10.dp).semantics { heading() }.testTag("calendar-day-heading"), fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, color = FolioColors.Ink) }
    // No week that is all of the next month: the others have its room, to write in.
    val weeks = CalendarDays.date(day).let { of -> CalendarDays.monthGrid(of.year, of.month, host.words.firstWeekday).filter { week -> week.any { CalendarDays.date(it).month == of.month } } }
    if (beside) Row(Modifier.fillMaxSize().padding(start = side, end = side), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom = bottomSpace - 16.dp)) { 
            MonthGrid(host, day, weeks, ((room - 6.dp) / weeks.size).coerceAtLeast(80.dp), true, linesOf, if (memo != null) onTurn else null, onDay)
        }
        if (memo != null) Column(Modifier.width(if (wide >= 1000.dp) 380.dp else 320.dp).padding(bottom = bottomSpace - 16.dp)) { heading(); DayAndMemo(memo, day, true, Modifier.weight(1f), panel) }
        else Column(Modifier.width(320.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom = bottomSpace)) { heading(); panel(Modifier.fillMaxWidth()); WriteRow(host, day) }
    }
    // As a paper planner: the month above, and under it what was done that day beside the place to write.
    else if (memo != null) Column(Modifier.fillMaxSize().padding(start = side, end = side, bottom = maxOf(bottomSpace - 16.dp, keyboard + 8.dp))) {
        // The month makes way while a to-do is typed, so the list is not under the keyboard.
        // It is as tall in every month, so what is under it stays where it is.
        if (!(state.typing && keyboard > 120.dp)) MonthGrid(host, day, weeks, (room * .4f).coerceIn(350.dp, 520.dp) / weeks.size, titles, linesOf, onTurn, onDay)
        heading()
        DayAndMemo(memo, day, false, Modifier.weight(1f), panel)
    }
    else Column(Modifier.fillMaxSize().padding(bottom = if (state.typing) keyboard else 0.dp).verticalScroll(rememberScrollState()).padding(start = side, end = side, bottom = bottomSpace)) {
        // Always six weeks, so the day below stays where it is from month to month.
        MonthGrid(host, day, CalendarDays.date(day).let { CalendarDays.monthGrid(it.year, it.month, host.words.firstWeekday) }, if (titles) (room * .12f).coerceIn(80.dp, 100.dp) else 54.dp, titles, linesOf, null, onDay)
        Column(Modifier.fillMaxWidth().padding(start = pad - side, end = pad - side)) { heading(); panel(Modifier.fillMaxWidth()); WriteRow(host, day) }
    }
}

/** The chosen day and the place to write: one over the other [beside] the days, or side by side under them. */
@Composable
private fun DayAndMemo(memo: @Composable (Int, Modifier) -> Unit, day: Int, beside: Boolean, modifier: Modifier, panel: @Composable (Modifier) -> Unit) {
    if (beside) Column(modifier.fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Writing by hand is what this calendar is for: the page has the larger part.
        panel(Modifier.fillMaxWidth().weight(.55f))
        memo(day, Modifier.fillMaxWidth().weight(1f))
    }
    else Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        panel(Modifier.weight(.9f).fillMaxHeight())
        memo(day, Modifier.weight(1f).fillMaxHeight())
    }
}

@Composable
private fun MonthGrid(host: CalendarHost, chosen: Int, weeks: List<List<Int>>, cell: Dp, titles: Boolean, linesOf: @Composable (Int) -> List<DayLine>, onTurn: ((Int) -> Unit)?, onDay: (Int) -> Unit) {
    val style = LocalHomeStyle.current
    val date = CalendarDays.date(chosen)
    val shown = ((cell - 39.dp) / 18.dp).toInt().coerceAtLeast(1)
    WeekdayRow(host.words)
    val line = FolioColors.Hairline
    BoxWithConstraints(Modifier.padding(top = 6.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(FolioColors.Surface)) {
    val ratio = cell / (maxWidth / 7)
    Column {
        weeks.forEachIndexed { index, week ->
            Row(Modifier.fillMaxWidth().height(cell).drawBehind { if (index > 0) drawLine(line, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx()) }) {
                week.forEach { day ->
                    val lines = linesOf(day); val outside = CalendarDays.date(day).month != date.month; val on = day == chosen
                    val used = host.used(day)
                    Column(Modifier.weight(1f).fillMaxHeight().padding(2.dp).clip(RoundedCornerShape(14.dp))
                        .clickable(role = Role.Button) { onDay(day) }.clearAndSetSemantics {}.padding(if (titles) 2.dp else 3.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        // Each number stands under the name of its weekday.
                        DayNumber(day, day == host.today, outside, if (titles) 26.dp else 28.dp, on)
                        DayStroke(used, outside)
                        if (titles) {
                            // What does not fit is counted beside the last line that does.
                            Spacer(Modifier.height(1.dp))
                            lines.take(shown).forEachIndexed { at, line ->
                                val more = if (at == shown - 1) lines.size - shown else 0
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.weight(1f)) { Chip(line, outside) }
                                    if (more > 0) Text("+$more", Modifier.padding(start = 2.dp, end = 3.dp, bottom = 2.dp), fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, color = FolioColors.Muted)
                                }
                            }
                        } else {
                            // Titles would be cut here: a point for each thing, up to three. The chosen day says them below.
                            Row(Modifier.padding(top = 3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) { repeat(minOf(lines.size, 3)) { lines[it].let { line -> if (line.outside != null) CalendarDot(line.calendar, 5, outside) else Box(Modifier.size(5.dp).background(if (outside) FolioColors.Muted.copy(alpha = .5f) else style.accent, CircleShape)) } } }
                        }
                    }
                }
            }
        }
    }
    // Where the pen writes. Its strokes lie over what is printed there.
    if (onTurn != null) host.monthPen?.invoke(MonthSquares(weeks.first().first(), weeks.size, ratio, FolioColors.dark), chosen, Modifier.matchParentSize(), onDay, onTurn)
    // What a screen reader finds: over the pen, whose view would hide the days from it. It takes no touches.
    Column(Modifier.matchParentSize()) { weeks.forEach { week -> Row(Modifier.fillMaxWidth().weight(1f)) { week.forEach { day ->
        val label = dayLabel(host, day, linesOf(day), host.written(day)); val on = day == chosen
        Box(Modifier.weight(1f).fillMaxHeight().testTag("calendar-day-$day").semantics { contentDescription = label; selected = on; role = Role.Button; onClick { onDay(day); true } })
    } } } }
    }
}

@Composable
private fun Chip(line: DayLine, faint: Boolean) = if (line.outside != null) Row(Modifier.padding(start = 3.dp, bottom = 2.dp).fillMaxWidth().height(18.dp), verticalAlignment = Alignment.CenterVertically) {
    // Its calendar's colour in a point, and no ground: what is Folio's own stands out.
    CalendarDot(line.calendar, 6, faint)
    Text(line.title, Modifier.padding(start = 4.dp), fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, color = FolioColors.Ink.copy(alpha = if (faint) .5f else .85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
} else Text(line.title, Modifier.padding(bottom = 2.dp).fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(LocalHomeStyle.current.soft.copy(alpha = if (faint) .5f else 1f)).padding(horizontal = 5.dp, vertical = 1.dp),
    fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, color = LocalHomeStyle.current.title.copy(alpha = if (faint) .6f else 1f), maxLines = 1, overflow = TextOverflow.Ellipsis)

/** What the panel of the day shows, kept from day to day (so going from one to another compares like with like) and when the layout changes. */
private class PanelState(tab: String = "events", words: String = "") {
    var tab by mutableStateOf(tab)
    /** A to-do half written. */
    var words by mutableStateOf(words)
    var typing by mutableStateOf(false)
    companion object { val Saver = listSaver<PanelState, String>({ listOf(it.tab, it.words) }, { PanelState(it[0], it[1]) }) }
}

/** The chosen day beside or under its month: what happens, what is to do and what was done there, one at a time. */
@Composable
private fun DayPanel(host: CalendarHost, day: Int, lines: List<DayLine>, memo: Boolean, onEvent: (CalendarEvent) -> Unit, onAdd: () -> Unit, state: PanelState, modifier: Modifier) = Column(modifier.clip(RoundedCornerShape(20.dp)).background(FolioColors.Surface).border(1.dp, FolioColors.Hairline, RoundedCornerShape(20.dp)).testTag("calendar-panel")) {
    val happening = lines.filter { it.event?.todo != true }; val todos = remember(host.events, day, host.today) { CalendarNotes.todos(host.events, day, host.today) }
    val pages = host.pages[day].orEmpty().count { !it.own }
    fun counted(name: String, count: Int) = if (count == 0) name else "$name $count"
    FilterTabs(listOf("events" to counted(stringResource(Res.string.calendar_events), happening.size + pages), "todo" to counted(stringResource(Res.string.calendar_todo), todos.count { !it.done }),
        "activity" to counted(stringResource(Res.string.calendar_activity), host.notes[day].orEmpty().size + host.books[day].orEmpty().size)), state.tab, { state.tab = it }, Modifier.height(52.dp).padding(start = 2.dp))
    HorizontalDivider(color = FolioColors.Hairline)
    // With the memo beside it the card has a height of its own and its list goes on in it; another day's list starts at its top.
    val list = rememberSaveable(day, state.tab, saver = ScrollState.Saver) { ScrollState(0) }
    Column(if (memo) Modifier.fillMaxSize().verticalScroll(list) else Modifier.fillMaxWidth()) { when (state.tab) {
        "todo" -> DayTodos(host, day, todos, state, onEvent)
        "activity" -> DayWork(host, day)
        else -> DayEvents(host, day, happening, onAdd, onEvent)
    } }
}

/** The way to the day's page where there is no room to write on it in place. */
@Composable
internal fun WriteRow(host: CalendarHost, day: Int) {
    val own = host.pages[day].orEmpty().firstOrNull { it.own }
    val shape = RoundedCornerShape(6.dp)
    Row(Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(LocalHomeStyle.current.soft).clickable(role = Role.Button) { host.onWrite(day) }.padding(12.dp).testTag("calendar-write"), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(44.dp).aspectRatio(.625f).clip(shape).background(FolioColors.Page).border(1.dp, FolioColors.Hairline, shape)) { if (own != null) host.pagePreview(own, Modifier.fillMaxSize()) }
        Text(stringResource(Res.string.calendar_write), Modifier.weight(1f).padding(horizontal = 14.dp), fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, color = LocalHomeStyle.current.title)
        LucideGlyph(FolioIcons.Pencil, Modifier.padding(end = 6.dp).size(20.dp), LocalHomeStyle.current.title)
    }
}

/** What happens on the day, one group, then the pages of other notebooks put on it. The last row makes a new event. */
@Composable
private fun DayEvents(host: CalendarHost, day: Int, lines: List<DayLine>, onAdd: () -> Unit, onEvent: (CalendarEvent) -> Unit) {
    val pages = host.pages[day].orEmpty().filter { !it.own }
    val count = lines.size + pages.size + 1
    Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        lines.forEachIndexed { index, line -> EventRow(host, index, line, grouped(index, count), onEvent) }
        pages.forEachIndexed { index, page ->
            Row(Modifier.fillMaxWidth().clip(grouped(lines.size + index, count)).background(FolioColors.Surface).clickable(role = Role.Button) { host.onOpenPage(page) }.padding(12.dp).testTag("calendar-page-${page.pageId}"), verticalAlignment = Alignment.CenterVertically) {
                host.pagePreview(page, Modifier.width(36.dp).aspectRatio(.625f).clip(RoundedCornerShape(5.dp)).border(1.dp, FolioColors.Hairline, RoundedCornerShape(5.dp)))
                Text(page.title, Modifier.padding(horizontal = 14.dp).weight(1f), fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, color = FolioColors.Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                LucideGlyph(FolioIcons.Right, Modifier.padding(end = 6.dp).size(18.dp), FolioColors.Muted)
            }
        }
        Row(Modifier.fillMaxWidth().clip(grouped(count - 1, count)).background(FolioColors.Surface).clickable(role = Role.Button, onClick = onAdd).heightIn(min = 52.dp).padding(horizontal = 18.dp).testTag("calendar-add"), verticalAlignment = Alignment.CenterVertically) {
            HomeSymbol(Symbol.Plus, Modifier.size(20.dp), tint = LocalHomeStyle.current.title)
            Text(stringResource(Res.string.calendar_new_event), Modifier.padding(start = 12.dp), fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, color = LocalHomeStyle.current.title)
        }
    }
    if (lines.any { it.event?.let { event -> event.remind >= 0 } == true }) BlockedNotice(host)
}

/** Says that Android keeps the reminders of this list to itself, and leads to the place to change it. */
@Composable
private fun BlockedNotice(host: CalendarHost) {
    if (host.blocked) Column(Modifier.padding(top = 8.dp)) {
        Text(stringResource(Res.string.study_reminder_blocked), color = FolioColors.Danger, fontSize = 14.sp, lineHeight = 20.sp)
        TextButton(host.onOpenSettings, Modifier.offset(x = (-12).dp).heightIn(min = 48.dp).testTag("calendar-notifications")) { Text(stringResource(Res.string.study_reminder_allow), color = FolioColors.Ink) }
    }
}

/** What is to do, to tick off, and a line to write the next one: Done on the keyboard adds it and waits for another. */
@Composable
private fun DayTodos(host: CalendarHost, day: Int, todos: List<CalendarEvent>, state: PanelState, onEvent: (CalendarEvent) -> Unit) = Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
    val style = LocalHomeStyle.current; val count = todos.size + 1
    val words = state.words
    DisposableEffect(Unit) { onDispose { state.typing = false } }
    fun add() { if (words.isNotBlank()) { val typed = TypedTime.read(words, host.words.clock24); host.onSave(CalendarEvent(day = day, title = typed?.title ?: words.trim(), minute = typed?.minute ?: -1, todo = true)); state.words = "" } }
    // The line to write stands first, where it does not move as the list grows.
    Row(Modifier.fillMaxWidth().clip(grouped(0, count)).background(FolioColors.Surface).heightIn(min = 52.dp).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        HomeSymbol(Symbol.Plus, Modifier.size(20.dp), tint = style.title)
        val hint = stringResource(Res.string.calendar_add_todo)
        BasicTextField(words, { state.words = it.replace('\n', ' ').take(CalendarEvent.MAX_TITLE) }, Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 14.dp).onFocusChanged { state.typing = it.isFocused }.testTag("calendar-todo-new").semantics { contentDescription = hint }, singleLine = true,
            textStyle = LocalTextStyle.current.copy(fontSize = 16.sp, lineHeight = 21.sp, color = FolioColors.Ink), cursorBrush = SolidColor(style.accent),
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done), keyboardActions = KeyboardActions { add() }) { field ->
            Box { if (words.isEmpty()) Text(hint, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, color = style.title, maxLines = 1, overflow = TextOverflow.Ellipsis); field() }
        }
        if (words.isNotBlank()) HomeIconButton(Symbol.Check, hint, true, ::add, tag = "calendar-todo-add")
    }
    todos.forEachIndexed { index, todo -> key(todo.id) {
        Row(Modifier.fillMaxWidth().clip(grouped(index + 1, count)).background(FolioColors.Surface).heightIn(min = 52.dp).padding(start = 2.dp, end = 14.dp).testTag("calendar-todo-$index"), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(todo.done, { host.onSave(CalendarNotes.ticked(todo, it, host.today)) }, Modifier.testTag("calendar-tick-$index").semantics { contentDescription = todo.title })
            Column(Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { onEvent(todo) }.heightIn(min = 48.dp).padding(vertical = 6.dp).testTag("calendar-todo-open-$index"), verticalArrangement = Arrangement.Center) {
                Text(todo.title, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, color = if (todo.done) FolioColors.Muted else FolioColors.Ink, textDecoration = if (todo.done) TextDecoration.LineThrough else null, maxLines = 3, overflow = TextOverflow.Ellipsis)
                val late = !todo.done && todo.day < host.today
                val due = listOfNotNull(host.words.shortDay(todo.day).takeIf { late }, todo.minute.takeIf { it >= 0 }?.let { host.words.time(it) }).joinToString(", ")
                if (due.isNotEmpty()) Text(due, fontSize = 13.sp, lineHeight = 18.sp, color = if (late) FolioColors.Danger else FolioColors.Muted)
            }
            if (todo.remind >= 0 && !todo.done) LucideGlyph(FolioIcons.Bell, Modifier.padding(start = 8.dp).size(18.dp), style.accent)
        }
    } }
    if (todos.any { it.remind >= 0 && !it.done }) BlockedNotice(host)
}

/** The notes worked on and the books read that day. */
@Composable
private fun DayWork(host: CalendarHost, day: Int) {
    val notes = host.notes[day].orEmpty(); val books = host.books[day].orEmpty()
    if (notes.isEmpty() && books.isEmpty()) Text(stringResource(Res.string.calendar_nothing), Modifier.padding(16.dp), fontSize = 15.sp, lineHeight = 21.sp, color = FolioColors.Muted)
    WorkList(stringResource(Res.string.calendar_notes), notes) { note, shape -> NoteRow(host, note, shape) }
    WorkList(stringResource(Res.string.calendar_books), books) { book, shape ->
        val minutes = (book.millis / 60_000).toInt().coerceAtLeast(1)
        WorkRow(book.title, listOf(host.clock(book.at), pluralStringResource(Res.plurals.study_minutes, minutes, minutes)), shape, "calendar-book-${book.bookId}", { host.onOpenBook(book.bookId) }) {
            LucideGlyph(FolioIcons.Book, Modifier.padding(horizontal = 4.dp).size(22.dp), LocalHomeStyle.current.accent)
        }
    }
}

private fun DayNote.page(id: String) = DayPage(noteId, id, title, own = false, written = true)

/** A note worked on that day. With several pages, each is shown and opens by itself; the row opens the last one. */
@Composable
private fun NoteRow(host: CalendarHost, note: DayNote, shape: RoundedCornerShape) = Column(Modifier.fillMaxWidth().clip(shape).background(FolioColors.Surface)) {
    val one = note.pages.singleOrNull(); val several = note.pages.size > 1
    val details = listOfNotNull(host.clock(note.at), one?.let { stringResource(Res.string.home_page_chip, it.number) },
        if (several) pluralStringResource(Res.plurals.home_page_count, note.pages.size, note.pages.size) else null, if (note.made) stringResource(Res.string.calendar_made) else null)
    WorkRow(note.title, details, RoundedCornerShape(0.dp), "calendar-note-${note.noteId}", { host.onOpenPage(note.page(note.pageId)) }) {
        if (several) LucideGlyph(FolioIcons.Notebook, Modifier.padding(horizontal = 4.dp).size(22.dp), LocalHomeStyle.current.accent) else Sheet(host, note.page(note.pageId), Modifier.width(30.dp))
    }
    if (several) LazyRow(Modifier.fillMaxWidth(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        items(note.pages, key = { it.pageId }) { page ->
            val name = stringResource(Res.string.home_page_chip, page.number)
            Column(Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { host.onOpenPage(note.page(page.pageId)) }.semantics(mergeDescendants = true) { contentDescription = name }
                .padding(4.dp).testTag("calendar-edited-${page.pageId}"), horizontalAlignment = Alignment.CenterHorizontally) {
                Sheet(host, note.page(page.pageId), Modifier.width(48.dp))
                Text(page.number.toString(), Modifier.padding(top = 2.dp).clearAndSetSemantics {}, fontSize = 12.sp, lineHeight = 16.sp, color = FolioColors.Muted)
            }
        }
    }
}

@Composable
private fun Sheet(host: CalendarHost, page: DayPage, modifier: Modifier) =
    host.pagePreview(page, modifier.aspectRatio(.625f).clip(RoundedCornerShape(4.dp)).border(1.dp, FolioColors.Hairline, RoundedCornerShape(4.dp)))

/** What was done on a day, under its own heading. */
@Composable
private fun <T> WorkList(title: String, items: List<T>, row: @Composable (T, RoundedCornerShape) -> Unit) {
    if (items.isEmpty()) return
    Text(title, Modifier.padding(start = 16.dp, top = 12.dp, bottom = 2.dp).semantics { heading() }, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = FolioColors.Muted)
    Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) { items.forEachIndexed { index, item -> row(item, grouped(index, items.size)) } }
}

@Composable
private fun WorkRow(title: String, details: List<String>, shape: RoundedCornerShape, tag: String, onOpen: () -> Unit, picture: @Composable () -> Unit) =
    Row(Modifier.fillMaxWidth().clip(shape).background(FolioColors.Surface).clickable(role = Role.Button, onClick = onOpen).heightIn(min = 60.dp).padding(horizontal = 12.dp, vertical = 6.dp).testTag(tag), verticalAlignment = Alignment.CenterVertically) {
        picture()
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, color = FolioColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(details.filter { it.isNotEmpty() }.joinToString(" · "), fontSize = 13.sp, lineHeight = 18.sp, color = FolioColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }

@Composable
private fun EventRow(host: CalendarHost, index: Int, line: DayLine, shape: RoundedCornerShape, onEvent: (CalendarEvent) -> Unit) {
    val event = line.event
    Row(Modifier.fillMaxWidth().clip(shape).background(FolioColors.Surface).then(if (event != null) Modifier.clickable(role = Role.Button) { onEvent(event) } else line.onOpen?.let { Modifier.clickable(role = Role.Button, onClick = it) } ?: Modifier).heightIn(min = 64.dp).padding(start = 18.dp, end = 4.dp).testTag("calendar-event-$index"), verticalAlignment = Alignment.CenterVertically) {
        if (line.outside != null) Box(Modifier.padding(end = 12.dp)) { CalendarDot(line.calendar, 10) }
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(line.title, fontSize = 17.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold, color = FolioColors.Ink, maxLines = 3, overflow = TextOverflow.Ellipsis)
            val detail = listOfNotNull(event?.takeIf { !it.allDay }?.let { host.words.time(it.minute) + if (it.until >= 0) " – " + host.words.time(it.until % DayHours.MINUTES) else "" }, event?.repeat?.takeIf { it.isNotEmpty() }?.let { repeatName(it) }, line.outside?.let { outsideTime(it, host.words) }, line.outside?.event?.place?.takeIf { it.isNotEmpty() }).joinToString(" · ")
            if (detail.isNotEmpty()) Text(detail, fontSize = 14.sp, lineHeight = 19.sp, color = FolioColors.Muted)
        }
        if (event != null) {
            val on = event.remind >= 0
            val label = stringResource(Res.string.calendar_reminder); val state = if (on) remindName(event.remind) else stringResource(Res.string.calendar_remind_never)
            // Turned off and on again, it rings as long before as it did.
            var before by rememberSaveable(event.id) { mutableStateOf(0) }
            IconButton({ if (on) before = event.remind; host.onSave(event.copy(remind = if (on) -1 else before)) }, Modifier.size(52.dp).testTag("calendar-bell-$index").semantics { contentDescription = label; stateDescription = state }) {
                Box(Modifier.size(38.dp).background(if (on) LocalHomeStyle.current.soft else Color.Transparent, CircleShape), contentAlignment = Alignment.Center) {
                    LucideGlyph(FolioIcons.Bell, Modifier.size(20.dp), if (on) LocalHomeStyle.current.accent else FolioColors.Muted)
                }
            }
        }
    }
}

@Composable
private fun repeatName(repeat: String) = stringResource(when (repeat) {
    CalendarEvent.DAY -> Res.string.calendar_repeat_day; CalendarEvent.WEEK -> Res.string.calendar_repeat_week
    CalendarEvent.MONTH -> Res.string.calendar_repeat_month; CalendarEvent.YEAR -> Res.string.calendar_repeat_year
    else -> Res.string.calendar_repeat_never
})

@Composable
private fun remindName(minutes: Int) = stringResource(when {
    minutes < 0 -> Res.string.calendar_remind_never; minutes == 0 -> Res.string.calendar_remind_now; minutes <= 10 -> Res.string.calendar_remind_10
    minutes <= 60 -> Res.string.calendar_remind_hour; minutes <= 1_440 -> Res.string.calendar_remind_day; else -> Res.string.calendar_remind_week
})

/** Any day, on Material's own calendar. It works in UTC midnights, so a day is a day whatever the time zone. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DayPicker(day: Int, onDismiss: () -> Unit, onDay: (Int) -> Unit) {
    val state = rememberDatePickerState(initialSelectedDateMillis = day * DAY)
    DatePickerDialog(onDismiss, confirmButton = { TextButton({ onDay(state.selectedDateMillis?.let { CalendarDays.stored((it / DAY).toInt()) }?.takeIf { it > 0 } ?: day) }, Modifier.testTag("calendar-pick")) { Text(stringResource(Res.string.calendar_choose)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(Res.string.home_cancel)) } }) { DatePicker(state) }
}

/** One thing to set about an event: its sign, its name and what it is now; the whole line is the button. */
@Composable
private fun Setting(icon: ImageVector, name: String, value: String, tag: String, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 60.dp).padding(horizontal = 24.dp).testTag(tag), verticalAlignment = Alignment.CenterVertically) {
    LucideGlyph(icon, Modifier.size(21.dp), FolioColors.Muted)
    Text(name, Modifier.padding(start = 18.dp, end = 12.dp).weight(1f), fontSize = 16.sp, lineHeight = 21.sp, color = FolioColors.Ink)
    Text(value, Modifier.widthIn(max = 220.dp), fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, color = LocalHomeStyle.current.title, textAlign = TextAlign.End)
}

@Composable
private fun <T> SettingMenu(icon: ImageVector, name: String, options: List<Pair<T, String>>, chosen: T, tag: String, optionTag: String, onChoose: (T) -> Unit) = Box {
    var open by remember { mutableStateOf(false) }
    Setting(icon, name, options.first { it.first == chosen }.second, tag) { open = true }
    // Under the value it changes.
    Box(Modifier.align(Alignment.BottomEnd).padding(end = 24.dp)) {
        DropdownMenu(open, { open = false }, Modifier.widthIn(min = 200.dp)) {
            options.forEach { (value, text) -> DropdownMenuItem(text = { Text(text, fontSize = 16.sp) }, onClick = { open = false; onChoose(value) }, modifier = Modifier.testTag("$optionTag-$value"),
                trailingIcon = if (value == chosen) { { LucideGlyph(FolioIcons.Check, Modifier.size(18.dp), LocalHomeStyle.current.accent) } } else null) }
        }
    }
}

/** Makes an event or changes one: what, when, whether to remind the person and whether it comes back. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EventDialog(event: CalendarEvent?, onDay: Int, atMinute: Int, written: (suspend (download: Boolean) -> String?)?, words: CalendarWords, folders: List<NoteFolder>, onDismiss: () -> Unit, onDelete: (String) -> Unit, onSave: (CalendarEvent, exams: Map<String, Int>) -> Unit) =
    HomeWindow(stringResource(if (event == null) Res.string.calendar_new_event else if (event.todo) Res.string.calendar_edit_todo else Res.string.calendar_edit_event), "calendar-event", onDismiss) {
        val from = event ?: CalendarEvent(day = onDay, title = "", minute = atMinute, length = if (atMinute >= 0) minOf(60, DayHours.MINUTES - atMinute) else 0)
        var title by rememberSaveable { mutableStateOf(from.title) }
        var day by rememberSaveable { mutableStateOf(from.day) }
        var minute by rememberSaveable { mutableStateOf(from.minute) }
        var length by rememberSaveable { mutableStateOf(from.length) }
        // The time of a new event can be typed with its name, until it is set below.
        var set by rememberSaveable { mutableStateOf(event != null) }
        val typed = remember(title, set) { if (set) null else TypedTime.read(title, words.clock24) }
        LaunchedEffect(typed?.minute, typed?.length, set) { if (!set) { minute = typed?.minute ?: from.minute; length = if (typed == null) from.length else if (typed.length > 0) typed.length else minOf(60, DayHours.MINUTES - typed.minute) } }
        var remind by rememberSaveable { mutableStateOf(from.remind) }
        var repeat by rememberSaveable { mutableStateOf(from.repeat) }
        // Folders made to have their exam on this day, or not any more: saved with the event, on the day it has then.
        var exams by remember { mutableStateOf(emptyMap<String, Boolean>()) }
        var picking by rememberSaveable { mutableStateOf("") }
        // A new event begins with its name.
        val focus = remember { FocusRequester() }; val keyboard = LocalSoftwareKeyboardController.current
        LaunchedEffect(Unit) { if (event == null && title.isEmpty() && written == null) focus.requestFocus() }
        // What was written at this hour is its name, once the device can read it.
        var unread by rememberSaveable { mutableStateOf(false) }; var reading by remember { mutableStateOf(false) }; var failed by rememberSaveable { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        fun read(download: Boolean) { scope.launch {
            reading = download
            val words = written?.invoke(download); reading = false
            if (words == null) { unread = true; failed = download } else { unread = false; failed = words.isBlank(); if (title.isBlank()) title = words.trim().take(CalendarEvent.MAX_TITLE) }
        } }
        LaunchedEffect(Unit) { if (written != null && title.isEmpty()) read(false) }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            OutlinedTextField(title, { title = it.replace('\n', ' ').take(CalendarEvent.MAX_TITLE) }, Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 8.dp).focusRequester(focus).testTag("calendar-event-title"),
                label = { Text(stringResource(Res.string.calendar_event_title)) }, textStyle = LocalTextStyle.current.copy(fontSize = 18.sp, lineHeight = 24.sp), maxLines = 3, shape = RoundedCornerShape(14.dp),
                supportingText = if (event == null) ({ Text(stringResource(Res.string.calendar_type_time, if (words.clock24) "15:00" else "3 pm"), Modifier.testTag("calendar-event-hint")) }) else null,
                // Done puts the keyboard away: on a screen lying down it covers Save.
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done), keyboardActions = KeyboardActions { keyboard?.hide() })
            if (unread && title.isBlank()) Row(Modifier.fillMaxWidth().clickable(enabled = !reading, role = Role.Button) { read(true) }.heightIn(min = 60.dp).padding(horizontal = 24.dp, vertical = 8.dp).testTag("calendar-read-hand"), verticalAlignment = Alignment.CenterVertically) {
                if (reading) CircularProgressIndicator(Modifier.size(21.dp), strokeWidth = 2.dp) else LucideGlyph(FolioIcons.Pencil, Modifier.size(21.dp), LocalHomeStyle.current.accent)
                Column(Modifier.padding(start = 18.dp)) {
                    Text(stringResource(Res.string.calendar_read_hand), fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, color = LocalHomeStyle.current.title)
                    Text(stringResource(if (failed && !reading) Res.string.calendar_read_hand_failed else Res.string.calendar_read_hand_detail), fontSize = 14.sp, lineHeight = 19.sp, color = FolioColors.Muted)
                }
            }
            Setting(FolioIcons.Calendar, stringResource(Res.string.calendar_day), words.shortDay(day), "calendar-event-day") { picking = "day" }
            // The whole line is the switch, so its name is said with it.
            Row(Modifier.fillMaxWidth().toggleable(minute < 0, role = Role.Switch) { set = true; minute = if (it) -1 else 9 * 60 }.heightIn(min = 60.dp).padding(horizontal = 24.dp).testTag("calendar-event-all-day"), verticalAlignment = Alignment.CenterVertically) {
                LucideGlyph(FolioIcons.Light, Modifier.size(21.dp), FolioColors.Muted)
                Text(stringResource(Res.string.calendar_all_day), Modifier.weight(1f).padding(start = 18.dp, end = 12.dp), fontSize = 16.sp, lineHeight = 21.sp, color = FolioColors.Ink)
                PreferenceSwitch(minute < 0) {}
            }
            if (minute >= 0) Setting(FolioIcons.Recent, stringResource(Res.string.calendar_time), words.time(minute), "calendar-event-time") { picking = "time" }
            if (minute >= 0 && !from.todo) {
                val none = stringResource(Res.string.calendar_no_end)
                val lengths = (LENGTHS + length).distinct().sorted().filter { it == length || minute + it <= DayHours.MINUTES }
                SettingMenu(FolioIcons.Timer, stringResource(Res.string.calendar_ends), lengths.map { it to if (it == 0) none else words.time(minOf(minute + it, DayHours.MINUTES) % DayHours.MINUTES) }, length, "calendar-event-ends", "calendar-ends") { set = true; length = it }
            }
            SettingMenu(FolioIcons.Bell, stringResource(Res.string.calendar_reminder), (CalendarEvent.REMINDERS + remind).distinct().sorted().map { it to remindName(it) }, remind, "calendar-event-remind", "calendar-remind") { remind = it }
            if (!from.todo) SettingMenu(FolioIcons.Repeat, stringResource(Res.string.calendar_repeat), CalendarEvent.REPEATS.map { it to repeatName(it) }, repeat, "calendar-event-repeat", "calendar-repeat") { repeat = it }
            if (!from.todo) ExamSetting(folders, day, words, exams) { folder, on -> exams = exams + (folder to on) }
        }
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 24.dp, top = 12.dp, bottom = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            if (event != null) TextButton({ onDelete(event.id) }, Modifier.heightIn(min = 48.dp).testTag("calendar-event-delete")) { Text(stringResource(Res.string.calendar_delete), color = FolioColors.Danger) }
            Spacer(Modifier.weight(1f))
            Button({ onSave(from.copy(day = day, title = typed?.title ?: title.trim(), minute = minute, remind = remind, repeat = repeat, length = if (minute < 0) 0 else length), exams.mapValues { (_, on) -> if (on) day else 0 }) }, Modifier.heightIn(min = 48.dp).testTag("calendar-event-save"), enabled = title.isNotBlank(), contentPadding = PaddingValues(horizontal = 28.dp)) {
                Text(stringResource(Res.string.calendar_save), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        if (picking == "day") DayPicker(day, { picking = "" }) { day = it; picking = "" }
        if (picking == "time") {
            val state = rememberTimePickerState(minute.coerceAtLeast(0) / 60, minute.coerceAtLeast(0) % 60, words.clock24)
            AlertDialog({ picking = "" }, text = { TimePicker(state, Modifier.verticalScroll(rememberScrollState())) },
                confirmButton = { TextButton({ set = true; minute = state.hour * 60 + state.minute; picking = "" }, Modifier.testTag("calendar-pick")) { Text(stringResource(Res.string.calendar_choose)) } },
                dismissButton = { TextButton({ picking = "" }) { Text(stringResource(Res.string.home_cancel)) } })
        }
    }

/** An event of another calendar: what it says, and what Folio can do with it, which is to prepare for it. */
@Composable
private fun OutsideWindow(line: DayLine, day: Int, words: CalendarWords, exam: @Composable () -> Unit, onDismiss: () -> Unit) = HomeWindow(line.title, "calendar-outside", onDismiss) {
    val outside = line.outside ?: return@HomeWindow
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        @Composable fun Fact(text: String, sign: @Composable () -> Unit) = Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(21.dp), contentAlignment = Alignment.Center) { sign() }
            Text(text, Modifier.padding(start = 18.dp), fontSize = 16.sp, lineHeight = 22.sp, color = FolioColors.Ink)
        }
        Fact(words.fullDay(day) + "\n" + (outsideTime(outside, words) ?: stringResource(Res.string.calendar_all_day))) { LucideGlyph(FolioIcons.Recent, Modifier.size(21.dp), FolioColors.Muted) }
        if (outside.event.place.isNotEmpty()) Fact(outside.event.place) { LucideGlyph(Lucide.MapPin, Modifier.size(21.dp), FolioColors.Muted) }
        line.calendar?.let { Fact(it.name) { CalendarDot(it, 14) } }
        exam()
    }
}

internal fun outsideTime(line: OutsideLine, words: CalendarWords) = when {
    line.minute >= 0 && line.until >= 0 -> words.time(line.minute) + " – " + words.time(line.until)
    line.minute >= 0 -> words.time(line.minute)
    line.until >= 0 -> "– " + words.time(line.until)
    else -> null
}

/** The folders whose exam is on [day], which Study then prepares for. [changed] is what was chosen here and not saved yet. */
@Composable
private fun ExamSetting(folders: List<NoteFolder>, day: Int, words: CalendarWords, changed: Map<String, Boolean> = emptyMap(), onChoose: (folder: String, on: Boolean) -> Unit) {
    val shown = folders.filter { it.deletedAt == 0L }
    if (shown.isEmpty()) return
    fun on(folder: NoteFolder) = changed[folder.id] ?: (folder.exam == day)
    var open by remember { mutableStateOf(false) }
    Box {
        Setting(FolioIcons.Flashcards, stringResource(Res.string.calendar_exam_of), shown.filter(::on).joinToString { it.name }.ifEmpty { stringResource(Res.string.calendar_exam_none) }, "calendar-exam") { open = true }
        Box(Modifier.align(Alignment.BottomEnd).padding(end = 24.dp)) {
            DropdownMenu(open, { open = false }, Modifier.widthIn(min = 200.dp)) {
                shown.forEach { folder -> DropdownMenuItem({
                    // Choosing it moves the exam it has.
                    Column { Text(folder.name, fontSize = 16.sp); if (folder.exam > 0 && folder.exam != day) Text(words.fullDay(folder.exam), fontSize = 13.sp, lineHeight = 18.sp, color = FolioColors.Muted) }
                }, { open = false; onChoose(folder.id, !on(folder)) }, Modifier.testTag("calendar-exam-${folder.id}"),
                    trailingIcon = if (on(folder)) { { LucideGlyph(FolioIcons.Check, Modifier.size(18.dp), LocalHomeStyle.current.accent) } } else null) }
            }
        }
    }
}

private const val DAY = 86_400_000L

/** How long an event can be said to last, in minutes; 0 leaves its end open. */
private val LENGTHS = listOf(0, 15, 30, 45, 60, 90, 120, 180, 240, 360, 480)
