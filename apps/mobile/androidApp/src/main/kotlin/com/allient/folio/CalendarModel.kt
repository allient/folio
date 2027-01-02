package com.allient.folio

import android.Manifest
import android.content.Context
import android.os.Build
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.allient.folio.home.CalendarHost
import com.allient.folio.home.CalendarWords
import com.allient.folio.home.WEEK_OF_DEVICE
import com.allient.folio.home.OutsideHost
import com.allient.folio.reader.ReaderDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private const val DAY_MILLIS = 86_400_000L
private const val WEEK_START = "week-start"

/** Dates and times in [locale]. The week begins on [weekStart], or where the device's region begins it, whatever language Folio speaks. */
internal fun calendarWords(context: Context, locale: Locale = Locale.getDefault(), weekStart: Int = WEEK_OF_DEVICE): CalendarWords {
    // Days are UTC midnights here, so no time zone can move one.
    fun format(pattern: String) = SimpleDateFormat(pattern, locale).apply { timeZone = TimeZone.getTimeZone("UTC") }
    fun best(skeleton: String) = format(DateFormat.getBestDateTimePattern(locale, skeleton))
    fun SimpleDateFormat.of(day: Int) = format(Date(day * DAY_MILLIS)).replaceFirstChar { it.titlecase(locale) }
    val clock24 = DateFormat.is24HourFormat(context)
    val month = format("LLLL"); val weekday = format("ccc"); val weekdayName = format("cccc"); val monthYear = best("yMMMM"); val fullDay = best("EEEEdMMMM"); val shortDay = best("yMMMd"); val time = best(if (clock24) "Hm" else "hm")
    val region = android.content.res.Resources.getSystem().configuration.locales[0]
    return CalendarWords(
        firstWeekday = if (weekStart in 0..6) weekStart else (java.util.Calendar.getInstance(region).firstDayOfWeek + 5) % 7, clock24 = clock24,
        month = { month.of(CalendarDays.of(2027, it, 1)) },
        // 4 January 2027 is a Monday.
        weekday = { weekday.of(CalendarDays.of(2027, 1, 4) + it) },
        weekdayName = { weekdayName.of(CalendarDays.of(2027, 1, 4) + it) },
        monthYear = { year, number -> monthYear.of(CalendarDays.of(year, number, 1)) },
        fullDay = { fullDay.of(it) }, shortDay = { shortDay.of(it) },
        time = { time.format(Date(it * 60_000L)) },
    )
}

/** Keeps the reminders in step with the events, whoever changed them: the person, a restored backup or the sync folder. */
@Composable
internal fun CalendarRemindersEffect(notebooks: List<Notebook>, ready: Boolean) {
    val context = LocalContext.current
    val events = remember(notebooks) { CalendarNotes.events(notebooks) }
    LaunchedEffect(events, ready) { if (ready) withContext(Dispatchers.IO) { CalendarReminders.update(context, events) } }
}

/** The calendar over the notebooks of [repository]. [onOpen] opens a page of one of them. */
@Composable
internal fun rememberCalendarHost(repository: NotebookViewModel, books: List<ReaderDocument>, today: Int, asked: Int?, onAskedShown: () -> Unit, onBook: (String) -> Unit, onOpen: (notebookId: String, pageId: String) -> Unit): CalendarHost {
    val context = LocalContext.current
    val resources = LocalResources.current
    val notebooks = repository.notebooks
    val events = remember(notebooks) { CalendarNotes.events(notebooks) }
    val pages = remember(notebooks) { CalendarNotes.pages(notebooks) }
    var allowed by remember { mutableStateOf(StudyReminder.allowed(context)) }
    var resumed by remember { mutableStateOf(0) }
    LifecycleResumeEffect(Unit) { allowed = StudyReminder.allowed(context); resumed++; onPauseOrDispose {} }
    // Read again when the person comes back from a note or a book. The memo of a day changes neither list, so writing it reads nothing.
    var logged by remember { mutableStateOf(emptyList<NoteEdit>()) }
    var read by remember { mutableStateOf(emptyMap<Int, List<ReadingStatistics.BookTime>>()) }
    LaunchedEffect(resumed) {
        withContext(Dispatchers.IO) {
            NoteEdits.read(context) to runCatching { ReadingStatistics(context).use { it.days() } }.onFailure { AppAnalytics.recordFailure(it, "calendar_reading") }.getOrDefault(emptyMap())
        }.let { (edits, days) -> logged = edits; read = days }
    }
    // Writing the memo changes only the calendar's notebook: the days are worked out again when another note changed.
    val kept = remember { arrayOf(emptyList<Notebook>()) }
    val others = notebooks.filter { it.calendar == 0 }.let { now -> if (now.size == kept[0].size && now.indices.all { now[it] === kept[0][it] }) kept[0] else now.also { kept[0] = it } }
    val worked = remember(logged, others, today) { val zone = ZoneId.systemDefault(); DayWork.notes(logged, others) { dayOf(it, zone) } }
    val readBooks = remember(read, books) {
        val here = books.filter { it.deletedAt == 0L }.associateBy { it.contentHash }
        read.mapValues { (_, times) -> times.mapNotNull { time -> here[time.hash]?.let { DayBook(it.id, it.title, time.at, time.millis, Stretch.joined(time.times)) } } }.filterValues { it.isNotEmpty() }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = StudyReminder.allowed(context) }
    val outside = remember { OutsideCalendars.of(context) }
    var refused by remember { mutableStateOf(false) }
    val askCalendars = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refused = !it; if (it) outside.showDevice(true) }
    val mayRead = remember(resumed, refused, outside.device) { outside.allowed() }
    val minuteOf = remember(today, resumed) { val zone = ZoneId.systemDefault(); { at: Long -> Instant.ofEpochMilli(at).atZone(zone).toLocalDateTime().let { it.toLocalDate().toEpochDay() * CalendarEvent.DAY_MINUTES + it.hour * 60 + it.minute } } }
    val outsideDays = remember(outside.events, today) { OutsideDays.byDay(outside.events, minuteOf) }
    val outsideHost = remember(outsideDays, outside.device, outside.deviceCalendars, outside.accounts, outside.reading, mayRead, refused, resumed) {
        OutsideHost(outsideDays, outside.device, outside.deviceCalendars, blocked = !mayRead && (refused || outside.device), outside.accounts, outside.reading,
            onDevice = { on -> if (on && !outside.allowed()) askCalendars.launch(Manifest.permission.READ_CALENDAR) else outside.showDevice(on) },
            onOpenSettings = { runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", context.packageName, null))) } },
            onShow = outside::showCalendar, onAdd = outside::add, onRemove = outside::remove, onRefresh = { outside.refresh(now = true) }, onSeen = { outside.refresh() }, visit = resumed)
    }
    val locale = LocalConfiguration.current.locales[0]
    val settings = remember { context.getSharedPreferences("calendar", Context.MODE_PRIVATE) }
    var weekStart by remember { mutableStateOf(settings.getInt(WEEK_START, WEEK_OF_DEVICE)) }
    val words = remember(resources, locale, weekStart) { calendarWords(context, locale, weekStart) }
    val hand = rememberCalendarPen()
    val (onMonth, onHours) = remember(notebooks.filter { it.calendar > 0 }) { MonthInk.days(notebooks) to HourInk.days(notebooks) }
    fun title(year: Int) = resources.getString(R.string.calendar_notebook, year.toString())
    return CalendarHost(today, events, pages, words,
        onSave = { event ->
            if (events.none { it.id == event.id }) AppAnalytics.event("calendar_event_added")
            repository.saveNotes(CalendarNotes.save(repository.notebooks, event, ::title, NotebookPage(template = memoPaper(settings))))
            if (event.remind >= 0 && !allowed && Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        },
        onDelete = { id -> repository.saveNotes(CalendarNotes.delete(repository.notebooks, id)) },
        onMove = { before, after, from, to, ink ->
            val had = repository.notebooks; val then = HourInk.drag(had, before, after, from, to, ink, ::title)
            repository.saveNotes(then);
            { repository.saveNotes(HourInk.undrag(repository.notebooks, had, then, before, ::title)) }
        },
        onWrite = { day ->
            val (notes, notebookId, pageId) = CalendarNotes.openDay(repository.notebooks, day, ::title, NotebookPage(template = memoPaper(settings)))
            if (notes !== repository.notebooks) repository.saveNotes(notes)
            onOpen(notebookId, pageId)
        },
        onOpenPage = { onOpen(it.notebookId, it.pageId) },
        pagePreview = { day, modifier ->
            notebooks.firstOrNull { it.id == day.notebookId }?.let { note -> note.pages.firstOrNull { it.id == day.pageId }?.let { NotebookPageThumbnail(it, modifier, bordered = false, pageAspect = note.widePageAspect) } }
        },
        blocked = !allowed, onOpenSettings = { openNotificationSettings(context) }, asked = asked, onAskedShown = onAskedShown,
        notes = worked, books = readBooks, onOpenBook = onBook,
        clock = { at -> words.time(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).let { it.hour * 60 + it.minute }) },
        monthPen = { squares, day, modifier, onDay, onTurn -> MonthPen(repository, squares, words.firstWeekday, day, hand, modifier, ::title, onDay, onTurn) },
        hourPen = { squares, hour, day, modifier, onTap, content -> HourPen(repository.notebooks, { repository.notebooks }, repository::saveNotes, squares, hour, day, hand, modifier, ::title, onTap, content) },
        onMonth = onMonth, onHours = onHours,
        penTools = { day, written -> PenTools(hand, day, written) }, written = { day, minute -> writtenAt(context, repository.notebooks, day, minute) },
        memo = { day, modifier -> DayMemo(repository, day, hand, modifier, ::title) { id, page -> onOpen(id, page) } }, outside = outsideHost,
        minuteOf = minuteOf, weekStart = weekStart, onWeekStart = { weekStart = it; settings.edit().putInt(WEEK_START, it).apply() })
}
