package com.allient.folio.home

import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.Canvas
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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.allient.folio.CalendarDays
import com.allient.folio.CalendarEvent
import com.allient.folio.CalendarNotes
import com.allient.folio.DayBook
import com.allient.folio.DayNote
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MapPin
import com.allient.folio.DayPage
import com.allient.folio.OutsideCalendar
import com.allient.folio.OutsideLine
import com.allient.folio.FolioColors
import com.allient.folio.FolioIcons
import com.allient.folio.LucideGlyph
import knotes.shared.generated.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** Dates and times in the person's language, from the platform. Months count from 1, weekdays from Monday (0). */
class CalendarWords(
    val firstWeekday: Int,
    val clock24: Boolean,
    val month: (Int) -> String,
    /** Two or three letters. */
    val weekday: (Int) -> String,
    /** "January 2027" in the language's own order. */
    val monthYear: (year: Int, month: Int) -> String,
    /** "Friday, 1 January". */
    val fullDay: (Int) -> String,
    /** "1 Jan 2027". */
    val shortDay: (Int) -> String,
    /** "Jan 10 – 16, 2027". */
    val range: (from: Int, to: Int) -> String,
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
    /** Calendars from outside Folio, or null where there are none to be had. */
    val outside: OutsideHost? = null,
)

private enum class CalendarView(val id: String) { Year("year"), Month("month"), Week("week"), Day("day") }

/** An event, one of another calendar ([outside]) or the exam of a folder on one day. */
private class DayLine(val title: String, val event: CalendarEvent?, val outside: OutsideLine? = null, val calendar: OutsideCalendar? = null, val onOpen: (() -> Unit)? = null) {
    val minute get() = event?.minute ?: outside?.minute ?: -1
}

/**
 * The calendar: a year, a month, a week or a day. The first three say what is on each day and whether something is written
 * there, and a tap goes closer; the day is where things are written, on a page like any other of a notebook.
 */
@Composable
internal fun CalendarScreen(host: CalendarHost, folders: List<NoteFolder>, bottomSpace: Dp, onExam: (Map<String, Int>) -> Unit = {}) {
    var viewId by rememberSaveable { mutableStateOf(CalendarView.Month.id) }
    var day by rememberSaveable { mutableStateOf(host.today) }
    // An event being made ("new") or changed (its id).
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var calendars by rememberSaveable { mutableStateOf(false) }
    var looking by remember { mutableStateOf<DayLine?>(null) }
    host.outside?.let { LaunchedEffect(it.visit) { it.onSeen() } }
    val view = CalendarView.entries.first { it.id == viewId }
    LaunchedEffect(host.asked) { host.asked?.let { day = it; viewId = CalendarView.Day.id; host.onAskedShown() } }
    val words = host.words
    val date = CalendarDays.date(day)
    val exams = remember(folders) { folders.filter { it.exam > 0 && it.deletedAt == 0L } }
    val examName: @Composable (NoteFolder) -> String = { stringResource(Res.string.calendar_exam, it.name) }
    val linesOf: @Composable (Int) -> List<DayLine> = { on -> exams.filter { it.exam == on }.map { DayLine(examName(it), null) } + remember(host.events, on, host.outside) {
        val outside = host.outside?.days?.get(on).orEmpty().map { line -> val calendar = host.outside?.calendar(line.event.calendar); DayLine(line.event.title.ifBlank { calendar?.name.orEmpty() }, null, line, calendar) }
        val mine = CalendarNotes.on(host.events, on).map { DayLine(it.title, it) }
        if (outside.isEmpty()) mine else (mine + outside.map { DayLine(it.title, null, it.outside, it.calendar) { looking = it } }).sortedBy { it.minute }
    } }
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
            }
            PageSheet {
                if (!wide) ViewTabs(view, Modifier.padding(horizontal = pad - 14.dp)) { viewId = it }
                Row(Modifier.fillMaxWidth().padding(start = pad, end = pad - 12.dp, top = if (wide) 8.dp else 0.dp).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                    val week = CalendarDays.weekStart(day, words.firstWeekday)
                    val heading = when (view) {
                        CalendarView.Year -> date.year.toString()
                        CalendarView.Month -> words.monthYear(date.year, date.month)
                        CalendarView.Week -> words.range(week, week + 6)
                        CalendarView.Day -> words.fullDay(day)
                    }
                    // A tap on the date goes to any other.
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.offset(x = (-10).dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClickLabel = stringResource(Res.string.calendar_choose)) { choosing = true }.heightIn(min = 48.dp).padding(horizontal = 10.dp).testTag("calendar-choose"), verticalAlignment = Alignment.CenterVertically) {
                            Text(heading, Modifier.weight(1f, fill = false).semantics { heading() }.testTag("calendar-heading"), fontSize = if (wide) 22.sp else 18.sp, lineHeight = if (wide) 28.sp else 24.sp, letterSpacing = (-.2).sp,
                                fontWeight = FontWeight.SemiBold, color = FolioColors.Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            LucideGlyph(FolioIcons.Down, Modifier.padding(start = 6.dp).size(16.dp), FolioColors.Muted)
                        }
                    }
                    val here = when (view) {
                        CalendarView.Year -> date.year == CalendarDays.date(host.today).year
                        CalendarView.Month -> CalendarDays.date(host.today).let { it.year == date.year && it.month == date.month }
                        CalendarView.Week -> host.today in week..week + 6
                        CalendarView.Day -> day == host.today
                    }
                    if (!here) TextButton({ day = host.today }, Modifier.heightIn(min = 48.dp).testTag("calendar-today")) { Text(stringResource(Res.string.calendar_today)) }
                    if (host.outside != null) HomeIconButton(Symbol.Gear, stringResource(Res.string.calendars_title), false, { calendars = true }, tag = "calendar-calendars")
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
                        CalendarView.Month -> MonthView(host, day, pad, bottomSpace, inPlace, linesOf, onEvent = { editing = it.id }, onAdd = { editing = "new" }, onOpen = { open(day, CalendarView.Day) }) { open(it, CalendarView.Month) }
                        CalendarView.Week -> WeekView(host, CalendarDays.weekStart(day, words.firstWeekday), pad, bottomSpace, linesOf) { open(it, CalendarView.Day) }
                        CalendarView.Day -> DayView(host, day, linesOf(day), wide, pad, bottomSpace) { editing = it.id }
                    }
                }
            }
        }
        val add = stringResource(Res.string.calendar_new_event)
        // Beside the memo it would lie over the writing: there the day's own heading has it.
        if (!inPlace || view != CalendarView.Month) FloatingActionButton({ editing = "new" }, Modifier.align(Alignment.BottomEnd).padding(end = pad - 4.dp, bottom = bottomSpace - 8.dp).testTag("calendar-add").semantics { contentDescription = add },
            shape = RoundedCornerShape(16.dp), containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
            HomeSymbol(Symbol.Plus, Modifier.size(24.dp), tint = LocalContentColor.current)
        }
    }
    host.outside?.let { if (calendars) OutsideCalendarsWindow(it, host.clock) { calendars = false } }
    looking?.let { line -> OutsideWindow(line, day, words, { ExamSetting(folders, day, words) { folder, on -> onExam(mapOf(folder to if (on) day else 0)) } }) { looking = null } }
    if (choosing) DayPicker(day, { choosing = false }) { open(it, view); choosing = false }
    editing?.let { id ->
        val event = host.events.firstOrNull { it.id == id }
        if (event != null || id == "new") EventDialog(event, day, words, folders, onDismiss = { editing = null }, onDelete = { host.onDelete(it); editing = null }) { saved, exams -> host.onSave(saved); if (exams.isNotEmpty()) onExam(exams); editing = null }
        else LaunchedEffect(id) { editing = null }
    }
}

@Composable
private fun ViewTabs(view: CalendarView, modifier: Modifier = Modifier, onView: (String) -> Unit) = FilterTabs(listOf(
    CalendarView.Year.id to stringResource(Res.string.calendar_year), CalendarView.Month.id to stringResource(Res.string.calendar_month),
    CalendarView.Week.id to stringResource(Res.string.calendar_week), CalendarView.Day.id to stringResource(Res.string.calendar_day)), view.id, onView, modifier)

/** The day's number; today's stands on the marker, which always means "you are here". */
@Composable
private fun DayNumber(day: Int, today: Boolean, faint: Boolean, size: Dp = 28.dp) = Box(Modifier.size(size).then(if (today) Modifier.background(FolioColors.Marker, CircleShape) else Modifier), contentAlignment = Alignment.Center) {
    Text(CalendarDays.date(day).day.toString(), fontSize = (size.value * .5f).sp, lineHeight = (size.value * .7f).sp, fontWeight = if (today) FontWeight.Bold else FontWeight.Medium,
        color = if (today) FolioColors.OnMarker else if (faint) FolioColors.Muted.copy(alpha = .6f) else FolioColors.Ink)
}

/** The sign of a day with something written: a line as a pen leaves it. */
@Composable
private fun PenLine(modifier: Modifier = Modifier) {
    val ink = LocalHomeStyle.current.accent
    Canvas(modifier.size(20.dp, 6.dp)) {
        val w = size.width; val h = size.height
        drawPath(Path().apply {
            moveTo(0f, h * .62f); cubicTo(w * .08f, h * -.05f, w * .2f, h * .02f, w * .22f, h * .6f); cubicTo(w * .24f, h * 1.1f, w * .34f, h * .95f, w * .42f, h * .45f)
            cubicTo(w * .5f, h * -.02f, w * .58f, h * .15f, w * .6f, h * .6f); cubicTo(w * .62f, h * 1.02f, w * .72f, h * .85f, w * .78f, h * .5f); cubicTo(w * .84f, h * .25f, w * .92f, h * .4f, w, h * .34f)
        }, ink, style = Stroke(1.7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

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
    val busy = remember(host.events, host.pages, exams, year) {
        val first = CalendarDays.of(year, 1, 1); val last = CalendarDays.of(year, 12, 31)
        // One pass over what happens in the year, never a look at every event for every day.
        HashSet<Int>().apply {
            host.pages.forEach { (day, pages) -> if (day in first..last && pages.any { it.written || !it.own }) add(day) }
            exams.forEach { add(it.exam) }
            host.events.forEach { event -> var on = event.next(first); while (on != null && on <= last) { add(on); on = event.next(on + 1) } }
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

private fun CalendarHost.work(day: Int) = notes[day].orEmpty().size + books[day].orEmpty().size

/** The sign of a day with notes worked on or books read, quieter than what the person put on the day; its list says which. */
@Composable
private fun WorkSign(count: Int, picture: Boolean, faint: Boolean) {
    if (count == 0) return
    val colour = FolioColors.Muted.copy(alpha = if (faint) .5f else .9f)
    if (picture) LucideGlyph(FolioIcons.Notebook, Modifier.size(14.dp), colour)
    else Box(Modifier.padding(vertical = 2.dp).size(12.dp, 2.dp).background(colour, CircleShape))
}

private fun CalendarHost.written(day: Int) = pages[day].orEmpty().any { it.written || !it.own }

/** The month, and what is on the chosen day under it or, with room, beside it. */
@Composable
private fun MonthView(host: CalendarHost, day: Int, pad: Dp, bottomSpace: Dp, inPlace: Boolean, linesOf: @Composable (Int) -> List<DayLine>, onEvent: (CalendarEvent) -> Unit, onAdd: () -> Unit, onOpen: () -> Unit, onDay: (Int) -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val beside = maxWidth >= 840.dp
    val side = if (maxWidth >= 600.dp) pad else 8.dp
    val room = maxHeight - bottomSpace - 28.dp
    val titles = maxWidth / 7 >= 72.dp
    val memo = host.memo?.takeIf { inPlace }; val wide = maxWidth
    // Another day's list starts at its top.
    val list = rememberSaveable(day, saver = ScrollState.Saver) { ScrollState(0) }
    val panel: @Composable (Modifier) -> Unit = { DayPanel(host, day, linesOf(day), onEvent, onOpen, if (memo != null) onAdd else null, it) }
    if (beside) Row(Modifier.fillMaxSize().padding(start = side, end = side), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom = bottomSpace - 16.dp)) { 
            // The grid has the height to itself: no week that is all of the next month, so the rest fit.
            val weeks = CalendarDays.date(day).let { of -> CalendarDays.monthGrid(of.year, of.month, host.words.firstWeekday).filter { week -> week.any { CalendarDays.date(it).month == of.month } } }
            MonthGrid(host, day, weeks, ((room - 6.dp) / weeks.size).coerceAtLeast(80.dp), true, linesOf, onDay)
        }
        if (memo != null) Column(Modifier.width(if (wide >= 1000.dp) 380.dp else 320.dp).fillMaxHeight().padding(bottom = bottomSpace - 16.dp)) {
            panel(Modifier.weight(.8f).verticalScroll(list))
            memo(day, Modifier.padding(top = 12.dp).fillMaxWidth().weight(1f))
        }
        else panel(Modifier.width(320.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom = bottomSpace + 56.dp))
    }
    // As a paper planner: the month above, and under it what was done that day beside the place to write.
    else if (memo != null) Column(Modifier.fillMaxSize().padding(start = side, end = side, bottom = bottomSpace - 16.dp)) {
        MonthGrid(host, day, CalendarDays.date(day).let { CalendarDays.monthGrid(it.year, it.month, host.words.firstWeekday) }, (room * .07f).coerceIn(54.dp, 84.dp), titles, linesOf, onDay)
        Row(Modifier.padding(top = 12.dp).fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            panel(Modifier.weight(.8f).fillMaxHeight().verticalScroll(list))
            memo(day, Modifier.weight(1f).fillMaxHeight())
        }
    }
    else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = side, end = side, bottom = bottomSpace + 56.dp)) {
        // Always six weeks, so the day below stays where it is from month to month.
        MonthGrid(host, day, CalendarDays.date(day).let { CalendarDays.monthGrid(it.year, it.month, host.words.firstWeekday) }, if (titles) (room * .12f).coerceIn(80.dp, 100.dp) else 54.dp, titles, linesOf, onDay)
        panel(Modifier.fillMaxWidth().padding(start = pad - side, end = pad - side, top = 12.dp))
    }
}

@Composable
private fun MonthGrid(host: CalendarHost, chosen: Int, weeks: List<List<Int>>, cell: Dp, titles: Boolean, linesOf: @Composable (Int) -> List<DayLine>, onDay: (Int) -> Unit) {
    val style = LocalHomeStyle.current
    val date = CalendarDays.date(chosen)
    val shown = ((cell - 36.dp) / 18.dp).toInt().coerceAtLeast(1)
    WeekdayRow(host.words)
    Column(Modifier.padding(top = 6.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(FolioColors.Surface)) {
        weeks.forEachIndexed { index, week ->
            if (index > 0) HorizontalDivider(color = FolioColors.Hairline)
            Row(Modifier.fillMaxWidth().height(cell)) {
                week.forEach { day ->
                    val lines = linesOf(day); val written = host.written(day); val outside = CalendarDays.date(day).month != date.month; val on = day == chosen
                    val label = dayLabel(host, day, lines, written)
                    val work = host.work(day)
                    val shape = RoundedCornerShape(14.dp)
                    Column(Modifier.weight(1f).fillMaxHeight().padding(2.dp).clip(shape).then(if (on) Modifier.border(2.dp, style.accent, shape) else Modifier)
                        .clickable(role = Role.Button) { onDay(day) }.testTag("calendar-day-$day").clearAndSetSemantics { contentDescription = label; selected = on }.padding(if (titles) 4.dp else 3.dp),
                        horizontalAlignment = if (titles) Alignment.Start else Alignment.CenterHorizontally) {
                        if (titles) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                DayNumber(day, day == host.today, outside, 26.dp)
                                if (written) PenLine(if (work > 0) Modifier.padding(start = 3.dp).width(14.dp) else Modifier.padding(start = 6.dp))
                                Spacer(Modifier.weight(1f))
                                WorkSign(work, true, outside)
                            }
                            // What does not fit is counted beside the last line that does.
                            lines.take(shown).forEachIndexed { at, line ->
                                val more = if (at == shown - 1) lines.size - shown else 0
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.weight(1f)) { Chip(line, outside) }
                                    if (more > 0) Text("+$more", Modifier.padding(start = 2.dp, end = 3.dp, bottom = 2.dp), fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, color = FolioColors.Muted)
                                }
                            }
                        } else {
                            DayNumber(day, day == host.today, outside, 28.dp)
                            if (!written) WorkSign(work, false, outside)
                            // Titles would be cut here: a point for each thing, up to three. The chosen day says them below.
                            Column(Modifier.padding(top = 2.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                if (written) PenLine()
                                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) { repeat(minOf(lines.size, 3)) { lines[it].let { line -> if (line.outside != null) CalendarDot(line.calendar, 5, outside) else Box(Modifier.size(5.dp).background(if (outside) FolioColors.Muted.copy(alpha = .5f) else style.accent, CircleShape)) } } }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Chip(line: DayLine, faint: Boolean) = if (line.outside != null) Row(Modifier.padding(start = 3.dp, bottom = 2.dp).fillMaxWidth().height(18.dp), verticalAlignment = Alignment.CenterVertically) {
    // Its calendar's colour in a point, and no ground: what is Folio's own stands out.
    CalendarDot(line.calendar, 6, faint)
    Text(line.title, Modifier.padding(start = 4.dp), fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, color = FolioColors.Ink.copy(alpha = if (faint) .5f else .85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
} else Text(line.title, Modifier.padding(bottom = 2.dp).fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(LocalHomeStyle.current.soft.copy(alpha = if (faint) .5f else 1f)).padding(horizontal = 5.dp, vertical = 1.dp),
    fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, color = LocalHomeStyle.current.title.copy(alpha = if (faint) .6f else 1f), maxLines = 1, overflow = TextOverflow.Ellipsis)

/** The chosen day beside or under its month: what is on it and its page, small. */
@Composable
private fun DayPanel(host: CalendarHost, day: Int, lines: List<DayLine>, onEvent: (CalendarEvent) -> Unit, onOpen: () -> Unit, onAdd: (() -> Unit)?, modifier: Modifier) = Column(modifier.testTag("calendar-panel")) {
    Row(verticalAlignment = Alignment.CenterVertically) { Row(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onOpen).heightIn(min = 48.dp).testTag("calendar-open-day"), verticalAlignment = Alignment.CenterVertically) {
        Text(host.words.fullDay(day), Modifier.weight(1f).semantics { heading() }, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, color = FolioColors.Ink)
        LucideGlyph(FolioIcons.Right, Modifier.padding(horizontal = 8.dp).size(18.dp), FolioColors.Muted)
    }
        if (onAdd != null) {
            val add = stringResource(Res.string.calendar_new_event)
            IconButton(onAdd, Modifier.size(48.dp).testTag("calendar-add").semantics { contentDescription = add }) {
                Box(Modifier.size(40.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) { HomeSymbol(Symbol.Plus, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onPrimary) }
            }
        }
    }
    DayList(host, day, lines, onEvent)
    // With the memo beside it there is nothing to open here.
    if (onAdd != null) return@Column
    val own = host.pages[day].orEmpty().firstOrNull { it.own }
    val shape = RoundedCornerShape(6.dp)
    Row(Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(LocalHomeStyle.current.soft).clickable(role = Role.Button) { host.onWrite(day) }.padding(12.dp).testTag("calendar-write"), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(44.dp).aspectRatio(.625f).clip(shape).background(FolioColors.Page).border(1.dp, FolioColors.Hairline, shape)) { if (own != null) host.pagePreview(own, Modifier.fillMaxSize()) }
        Text(stringResource(Res.string.calendar_write), Modifier.weight(1f).padding(horizontal = 14.dp), fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, color = LocalHomeStyle.current.title)
        LucideGlyph(FolioIcons.Pencil, Modifier.padding(end = 6.dp).size(20.dp), LocalHomeStyle.current.title)
    }
}

/** The events of a day, one group, then the pages of other notebooks put on it. */
@Composable
private fun DayList(host: CalendarHost, day: Int, lines: List<DayLine>, onEvent: (CalendarEvent) -> Unit) {
    val pages = host.pages[day].orEmpty().filter { !it.own }
    val count = lines.size + pages.size
    val notes = host.notes[day].orEmpty(); val books = host.books[day].orEmpty()
    if (count == 0 && notes.isEmpty() && books.isEmpty() && !host.written(day)) Text(stringResource(Res.string.calendar_nothing), Modifier.padding(top = 4.dp, bottom = 10.dp), fontSize = 15.sp, lineHeight = 21.sp, color = FolioColors.Muted)
    Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        lines.forEachIndexed { index, line -> EventRow(host, index, line, grouped(index, count), onEvent) }
        pages.forEachIndexed { index, page ->
            Row(Modifier.fillMaxWidth().clip(grouped(lines.size + index, count)).background(FolioColors.Surface).clickable(role = Role.Button) { host.onOpenPage(page) }.padding(12.dp).testTag("calendar-page-${page.pageId}"), verticalAlignment = Alignment.CenterVertically) {
                host.pagePreview(page, Modifier.width(36.dp).aspectRatio(.625f).clip(RoundedCornerShape(5.dp)).border(1.dp, FolioColors.Hairline, RoundedCornerShape(5.dp)))
                Text(page.title, Modifier.padding(horizontal = 14.dp).weight(1f), fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, color = FolioColors.Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                LucideGlyph(FolioIcons.Right, Modifier.padding(end = 6.dp).size(18.dp), FolioColors.Muted)
            }
        }
    }
    if (host.blocked && lines.any { it.event?.let { event -> event.remind >= 0 } == true }) Column(Modifier.padding(top = 8.dp)) {
        Text(stringResource(Res.string.study_reminder_blocked), color = FolioColors.Danger, fontSize = 14.sp, lineHeight = 20.sp)
        TextButton(host.onOpenSettings, Modifier.offset(x = (-12).dp).heightIn(min = 48.dp).testTag("calendar-notifications")) { Text(stringResource(Res.string.study_reminder_allow), color = FolioColors.Ink) }
    }
    WorkList(stringResource(Res.string.calendar_notes), "note", day, notes) { note, shape -> NoteRow(host, note, shape) }
    WorkList(stringResource(Res.string.calendar_books), "book", day, books) { book, shape ->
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

/** What was done on a day, under its own heading: the last few, and all of them when asked. */
@Composable
private fun <T> WorkList(title: String, id: String, day: Int, items: List<T>, row: @Composable (T, RoundedCornerShape) -> Unit) {
    if (items.isEmpty()) return
    var all by rememberSaveable(id, day) { mutableStateOf(false) }
    val shown = if (all || items.size <= WORK_SHOWN + 1) items else items.take(WORK_SHOWN)
    Text(title, Modifier.padding(top = 16.dp, bottom = 6.dp).semantics { heading() }, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = FolioColors.Muted)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) { shown.forEachIndexed { index, item -> row(item, grouped(index, shown.size)) } }
    if (shown.size < items.size) TextButton({ all = true }, Modifier.offset(x = (-12).dp).heightIn(min = 48.dp).testTag("calendar-all-$id")) { Text(stringResource(Res.string.calendar_show_all, items.size)) }
}
private const val WORK_SHOWN = 4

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
private fun WeekView(host: CalendarHost, start: Int, pad: Dp, bottomSpace: Dp, linesOf: @Composable (Int) -> List<DayLine>, onDay: (Int) -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val days = (start..start + 6).filter { it in CalendarDays.RANGE }
    val preview: @Composable (Int, Modifier) -> Unit = { day, modifier ->
        host.pages[day].orEmpty().firstOrNull { it.written || !it.own }?.let { host.pagePreview(it, modifier.clip(RoundedCornerShape(6.dp)).border(1.dp, FolioColors.Hairline, RoundedCornerShape(6.dp))) }
    }
    val time: @Composable (DayLine) -> Unit = { line -> line.minute.takeIf { it >= 0 }?.let { Text(host.words.time(it), fontSize = 12.sp, lineHeight = 16.sp, color = FolioColors.Muted) } }
    if (maxWidth >= 840.dp) Row(Modifier.fillMaxSize().padding(start = pad, end = pad, top = 4.dp, bottom = bottomSpace), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        days.forEach { day ->
            val lines = linesOf(day); val label = dayLabel(host, day, lines, host.written(day))
            Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(20.dp)).background(FolioColors.Surface).clickable(role = Role.Button) { onDay(day) }.testTag("calendar-day-$day").semantics { contentDescription = label }.padding(8.dp)) {
                Text(host.words.weekday(CalendarDays.weekday(day)), Modifier.padding(start = 4.dp), fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, color = FolioColors.Muted)
                DayNumber(day, day == host.today, false, 34.dp)
                Column(Modifier.weight(1f).padding(top = 8.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    lines.forEach { line -> Column { time(line); Text(line.title, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, color = FolioColors.Ink, maxLines = 3, overflow = TextOverflow.Ellipsis) } }
                }
                preview(day, Modifier.fillMaxWidth().aspectRatio(.625f))
            }
        }
    }
    else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = pad, end = pad, bottom = bottomSpace + 56.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        days.forEachIndexed { index, day ->
            val lines = linesOf(day); val label = dayLabel(host, day, lines, host.written(day))
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(grouped(index, days.size)).background(FolioColors.Surface).clickable(role = Role.Button) { onDay(day) }.testTag("calendar-day-$day").semantics { contentDescription = label }.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Row(Modifier.heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(host.words.weekday(CalendarDays.weekday(day)), Modifier.width(44.dp), fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, color = FolioColors.Muted, maxLines = 1)
                    DayNumber(day, day == host.today, false, 36.dp)
                }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp).align(Alignment.CenterVertically), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    lines.forEach { line -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { if (line.minute >= 0) Box(Modifier.width(66.dp)) { time(line) }; Text(line.title, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, color = FolioColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
                }
                preview(day, Modifier.width(56.dp).aspectRatio(.625f))
            }
        }
    }
}

/** The day: what is on it, and beside or under that the page to write on. */
@Composable
private fun DayView(host: CalendarHost, day: Int, lines: List<DayLine>, wide: Boolean, pad: Dp, bottomSpace: Dp, onEvent: (CalendarEvent) -> Unit) {
    val pages = host.pages[day].orEmpty()
    val own = pages.firstOrNull { it.own }
    val list: @Composable (Modifier) -> Unit = { modifier -> Column(modifier) { DayList(host, day, lines, onEvent) } }
    val sheet: @Composable (Modifier) -> Unit = { modifier ->
        val write = stringResource(Res.string.calendar_write)
        val shape = RoundedCornerShape(12.dp)
        Box(modifier.aspectRatio(.625f).clip(shape).background(FolioColors.Page).border(1.dp, FolioColors.Hairline, shape).clickable(onClickLabel = write, role = Role.Button) { host.onWrite(day) }.testTag("calendar-write"), contentAlignment = Alignment.Center) {
            if (own != null) host.pagePreview(own, Modifier.fillMaxSize())
            // Over the page only while it is empty: what is written there needs no words.
            if (own?.written != true) Row(Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.primary).padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                LucideGlyph(FolioIcons.Pencil, Modifier.size(20.dp), MaterialTheme.colorScheme.onPrimary)
                Text(write, Modifier.padding(start = 10.dp), fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimary)
            }
        }
    }
    if (wide) Row(Modifier.fillMaxSize().padding(start = pad, end = pad), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
        list(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = bottomSpace + 56.dp))
        Box(Modifier.weight(1.2f).fillMaxHeight().padding(bottom = bottomSpace), contentAlignment = Alignment.TopCenter) { sheet(Modifier) }
    }
    else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = pad, end = pad, bottom = bottomSpace + 56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        list(Modifier.fillMaxWidth()); Spacer(Modifier.height(16.dp)); sheet(Modifier.widthIn(max = 460.dp).fillMaxWidth())
    }
}

@Composable
private fun EventRow(host: CalendarHost, index: Int, line: DayLine, shape: RoundedCornerShape, onEvent: (CalendarEvent) -> Unit) {
    val event = line.event
    Row(Modifier.fillMaxWidth().clip(shape).background(FolioColors.Surface).then(if (event != null) Modifier.clickable(role = Role.Button) { onEvent(event) } else line.onOpen?.let { Modifier.clickable(role = Role.Button, onClick = it) } ?: Modifier).heightIn(min = 64.dp).padding(start = 18.dp, end = 4.dp).testTag("calendar-event-$index"), verticalAlignment = Alignment.CenterVertically) {
        if (line.outside != null) Box(Modifier.padding(end = 12.dp)) { CalendarDot(line.calendar, 10) }
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(line.title, fontSize = 17.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold, color = FolioColors.Ink, maxLines = 3, overflow = TextOverflow.Ellipsis)
            val detail = listOfNotNull(event?.takeIf { !it.allDay }?.let { host.words.time(it.minute) }, event?.repeat?.takeIf { it.isNotEmpty() }?.let { repeatName(it) }, line.outside?.let { outsideTime(it, host.words) }, line.outside?.event?.place?.takeIf { it.isNotEmpty() }).joinToString(" · ")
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
private fun EventDialog(event: CalendarEvent?, onDay: Int, words: CalendarWords, folders: List<NoteFolder>, onDismiss: () -> Unit, onDelete: (String) -> Unit, onSave: (CalendarEvent, exams: Map<String, Int>) -> Unit) =
    HomeWindow(stringResource(if (event == null) Res.string.calendar_new_event else Res.string.calendar_edit_event), "calendar-event", onDismiss) {
        val from = event ?: CalendarEvent(day = onDay, title = "")
        var title by rememberSaveable { mutableStateOf(from.title) }
        var day by rememberSaveable { mutableStateOf(from.day) }
        var minute by rememberSaveable { mutableStateOf(from.minute) }
        var remind by rememberSaveable { mutableStateOf(from.remind) }
        var repeat by rememberSaveable { mutableStateOf(from.repeat) }
        // Folders made to have their exam on this day, or not any more: saved with the event, on the day it has then.
        var exams by remember { mutableStateOf(emptyMap<String, Boolean>()) }
        var picking by rememberSaveable { mutableStateOf("") }
        // A new event begins with its name.
        val focus = remember { FocusRequester() }; val keyboard = LocalSoftwareKeyboardController.current
        LaunchedEffect(Unit) { if (event == null && title.isEmpty()) focus.requestFocus() }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            OutlinedTextField(title, { title = it.replace('\n', ' ').take(CalendarEvent.MAX_TITLE) }, Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 8.dp).focusRequester(focus).testTag("calendar-event-title"),
                label = { Text(stringResource(Res.string.calendar_event_title)) }, textStyle = LocalTextStyle.current.copy(fontSize = 18.sp, lineHeight = 24.sp), maxLines = 3, shape = RoundedCornerShape(14.dp),
                // Done puts the keyboard away: on a screen lying down it covers Save.
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done), keyboardActions = KeyboardActions { keyboard?.hide() })
            Setting(FolioIcons.Calendar, stringResource(Res.string.calendar_day), words.shortDay(day), "calendar-event-day") { picking = "day" }
            // The whole line is the switch, so its name is said with it.
            Row(Modifier.fillMaxWidth().toggleable(minute < 0, role = Role.Switch) { minute = if (it) -1 else 9 * 60 }.heightIn(min = 60.dp).padding(horizontal = 24.dp).testTag("calendar-event-all-day"), verticalAlignment = Alignment.CenterVertically) {
                LucideGlyph(FolioIcons.Light, Modifier.size(21.dp), FolioColors.Muted)
                Text(stringResource(Res.string.calendar_all_day), Modifier.weight(1f).padding(start = 18.dp, end = 12.dp), fontSize = 16.sp, lineHeight = 21.sp, color = FolioColors.Ink)
                PreferenceSwitch(minute < 0) {}
            }
            if (minute >= 0) Setting(FolioIcons.Recent, stringResource(Res.string.calendar_time), words.time(minute), "calendar-event-time") { picking = "time" }
            SettingMenu(FolioIcons.Bell, stringResource(Res.string.calendar_reminder), (CalendarEvent.REMINDERS + remind).distinct().sorted().map { it to remindName(it) }, remind, "calendar-event-remind", "calendar-remind") { remind = it }
            SettingMenu(FolioIcons.Repeat, stringResource(Res.string.calendar_repeat), CalendarEvent.REPEATS.map { it to repeatName(it) }, repeat, "calendar-event-repeat", "calendar-repeat") { repeat = it }
            ExamSetting(folders, day, words, exams) { folder, on -> exams = exams + (folder to on) }
        }
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 24.dp, top = 12.dp, bottom = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            if (event != null) TextButton({ onDelete(event.id) }, Modifier.heightIn(min = 48.dp).testTag("calendar-event-delete")) { Text(stringResource(Res.string.calendar_delete), color = FolioColors.Danger) }
            Spacer(Modifier.weight(1f))
            Button({ onSave(from.copy(day = day, title = title.trim(), minute = minute, remind = remind, repeat = repeat), exams.mapValues { (_, on) -> if (on) day else 0 }) }, Modifier.heightIn(min = 48.dp).testTag("calendar-event-save"), enabled = title.isNotBlank(), contentPadding = PaddingValues(horizontal = 28.dp)) {
                Text(stringResource(Res.string.calendar_save), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        if (picking == "day") DayPicker(day, { picking = "" }) { day = it; picking = "" }
        if (picking == "time") {
            val state = rememberTimePickerState(minute.coerceAtLeast(0) / 60, minute.coerceAtLeast(0) % 60, words.clock24)
            AlertDialog({ picking = "" }, text = { TimePicker(state, Modifier.verticalScroll(rememberScrollState())) },
                confirmButton = { TextButton({ minute = state.hour * 60 + state.minute; picking = "" }, Modifier.testTag("calendar-pick")) { Text(stringResource(Res.string.calendar_choose)) } },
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

private fun outsideTime(line: OutsideLine, words: CalendarWords) = when {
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
