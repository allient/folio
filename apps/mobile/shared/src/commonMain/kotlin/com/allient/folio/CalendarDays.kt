package com.allient.folio

/** A date of the Gregorian calendar; [month] and [day] count from 1. */
data class CalendarDate(val year: Int, val month: Int, val day: Int)

/** Dates as whole days since 1970-01-01, the way an exam day is stored. Pure sums: no time zone and no platform calendar. */
object CalendarDays {
    /** The days Folio keeps: 1970-01-02 to 2199-12-31. 0 means "no day". */
    val RANGE = 1..84_005

    fun stored(day: Int): Int = if (day in RANGE) day else 0

    /** The day number of a date (proleptic Gregorian, years counted from March so a leap day comes last). */
    fun of(year: Int, month: Int, day: Int): Int {
        val y = if (month <= 2) year - 1 else year
        val era = y.floorDiv(400)
        val ofEra = y - era * 400
        val ofYear = (153 * (month + (if (month > 2) -3 else 9)) + 2) / 5 + day - 1
        return era * 146_097 + ofEra * 365 + ofEra / 4 - ofEra / 100 + ofYear - 719_468
    }

    fun date(day: Int): CalendarDate {
        val z = day + 719_468
        val era = z.floorDiv(146_097)
        val ofEra = z - era * 146_097
        val yearOfEra = (ofEra - ofEra / 1_460 + ofEra / 36_524 - ofEra / 146_096) / 365
        val ofYear = ofEra - (365 * yearOfEra + yearOfEra / 4 - yearOfEra / 100)
        val shifted = (5 * ofYear + 2) / 153
        val month = if (shifted < 10) shifted + 3 else shifted - 9
        return CalendarDate(yearOfEra + era * 400 + (if (month <= 2) 1 else 0), month, ofYear - (153 * shifted + 2) / 5 + 1)
    }

    /** 0 is Monday, 6 is Sunday. */
    fun weekday(day: Int): Int = (day + 3).mod(7)

    fun daysIn(year: Int, month: Int): Int = when (month) {
        2 -> if (year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)) 29 else 28
        4, 6, 9, 11 -> 30
        else -> 31
    }

    /** The first day of the week [day] is in, for weeks that start on [firstWeekday] (0 is Monday). */
    fun weekStart(day: Int, firstWeekday: Int): Int = day - (weekday(day) - firstWeekday).mod(7)

    /** [day] moved by [months], on the last day of a month that is too short. */
    fun plusMonths(day: Int, months: Int): Int = date(day).let { from ->
        val index = from.year * 12 + from.month - 1 + months
        val year = index.floorDiv(12); val month = index.mod(12) + 1
        of(year, month, minOf(from.day, daysIn(year, month)))
    }

    /** The six weeks around the month: always six, so the grid keeps its height from one month to the next. */
    fun monthGrid(year: Int, month: Int, firstWeekday: Int): List<List<Int>> {
        val first = weekStart(of(year, month, 1), firstWeekday)
        return List(6) { week -> List(7) { first + week * 7 + it } }
    }
}

/**
 * Something on a day: a birthday, an appointment, a bill. It belongs to a calendar notebook ([Notebook.events]).
 * [minute] is the time as minutes since midnight, or -1 for the whole day. [remind] is how many minutes before it Folio
 * reminds the person (for a whole day, before [ALL_DAY_REMINDER]), or -1 for never. [edited] is when it was last saved:
 * of two copies of an event, the newer one counts.
 */
data class CalendarEvent(
    val id: String = newId(),
    val day: Int,
    val title: String,
    val minute: Int = -1,
    val remind: Int = -1,
    val repeat: String = "",
    val edited: Long = 0,
    /** Something to do by [day], which can be done, rather than something that happens then. It never repeats. */
    val todo: Boolean = false,
    /** The day it was done, or -1. [day] stays when it was due, so a tick can be taken back. */
    val doneOn: Int = -1,
    /** How many minutes it lasts, at most to the end of its day; 0: its end is not known. */
    val length: Int = 0,
) {
    /** The minute it ends at, or -1. */
    val until get() = if (minute >= 0 && length > 0) minOf(minute + length, DayHours.MINUTES) else -1
    val done get() = doneOn >= 0
    val allDay get() = minute < 0

    fun occursOn(on: Int): Boolean {
        if (on < day) return false
        if (on == day) return true
        return when (repeat) {
            DAY -> true
            WEEK -> (on - day) % 7 == 0
            MONTH, YEAR -> {
                val from = CalendarDays.date(day); val date = CalendarDays.date(on)
                (repeat == MONTH || date.month == from.month) && date.day == minOf(from.day, CalendarDays.daysIn(date.year, date.month))
            }
            else -> false
        }
    }

    /** The first day from [from] on it happens, or null when it is over. */
    fun next(from: Int): Int? = when {
        from <= day -> day
        repeat == DAY -> from
        repeat == WEEK -> from + (day - from).mod(7)
        repeat == MONTH -> month(from, 1)
        repeat == YEAR -> month(from, 12)
        else -> null
    }?.takeIf { it in CalendarDays.RANGE }

    /** Counted from the first day, so the 31st comes back after a short month. */
    private fun month(from: Int, every: Int): Int {
        val a = CalendarDays.date(day); val b = CalendarDays.date(from)
        var steps = ((b.year * 12 + b.month) - (a.year * 12 + a.month)) / every
        while (CalendarDays.plusMonths(day, steps * every) < from) steps++
        return CalendarDays.plusMonths(day, steps * every)
    }

    /** When its reminder for [on] is due, as minutes of local time since 1970-01-01. */
    fun reminderMinute(on: Int): Long = on * DAY_MINUTES + (if (allDay) ALL_DAY_REMINDER else minute) - remind

    /** The first reminder after [after] (minutes of local time) and the day it is about, or null. */
    fun nextReminder(after: Long): Pair<Long, Int>? {
        if (remind < 0) return null
        var on = next((after / DAY_MINUTES).toInt()) ?: return null
        while (reminderMinute(on) <= after) on = next(on + 1) ?: return null
        return reminderMinute(on) to on
    }

    companion object {
        const val DAY = "day"; const val WEEK = "week"; const val MONTH = "month"; const val YEAR = "year"
        val REPEATS = listOf("", DAY, WEEK, MONTH, YEAR)
        /** Minutes before: at the time, 10 minutes, an hour, a day, a week. */
        val REMINDERS = listOf(-1, 0, 10, 60, 1_440, 10_080)
        const val ALL_DAY_REMINDER = 9 * 60
        const val DAY_MINUTES = 1_440L
        const val MAX_TITLE = 200
        /** What happens all day first, then by time. */
        val ORDER = compareBy<CalendarEvent>({ it.minute }, { it.title.lowercase() }, { it.id })
    }
}

/** A page that stands on a day: the calendar's own, or one of any note the person put there. */
data class DayPage(val notebookId: String, val pageId: String, val title: String, val own: Boolean, val written: Boolean)

/** What the calendar shows, read from the notes; and the changes it makes to them. */
object CalendarNotes {
    fun pages(notebooks: List<Notebook>): Map<Int, List<DayPage>> {
        val found = HashMap<Int, MutableList<DayPage>>()
        for (note in notebooks) if (note.deletedAt == 0L) for (page in note.pages) if (page.day > 0)
            found.getOrPut(page.day) { mutableListOf() } += DayPage(note.id, page.id, note.title, note.calendar > 0,
                page.strokes.isNotEmpty() || page.texts.isNotEmpty() || page.images.isNotEmpty() || page.blocks.isNotEmpty())
        // One page is the day's own, whatever calendars there are; those of the others are listed under it.
        val order = notebooks.filter { it.calendar > 0 }.sortedWith(OLDEST).withIndex().associate { it.value.id to it.index }
        for ((day, all) in found) if (all.size > 1) {
            val own = all.filter { it.own }.minByOrNull { order.getValue(it.notebookId) }
            found[day] = all.map { if (it.own && it !== own) it.copy(own = false) else it }.sortedByDescending { it.own }.toMutableList()
        }
        return found
    }

    private val OLDEST = compareBy<Notebook>({ it.createdAt }, { it.id })

    /** [added] (a backup, a file) put before [notebooks]. Where there is a calendar of its year already, an added one is an ordinary note: its pages and events still show. */
    fun join(added: List<Notebook>, notebooks: List<Notebook>): List<Notebook> {
        val years = notebooks.mapNotNullTo(HashSet()) { note -> note.calendar.takeIf { it > 0 && note.deletedAt == 0L } }
        return added.map { if (it.calendar in years) it.copy(calendar = 0) else it } + notebooks
    }

    /** Every event once, as it was saved last: a restored copy of a calendar holds the same ones again, maybe older. */
    fun events(notebooks: List<Notebook>): List<CalendarEvent> =
        notebooks.filter { it.deletedAt == 0L }.flatMap { it.events }.sortedByDescending { it.edited }.distinctBy { it.id }

    fun on(events: List<CalendarEvent>, day: Int): List<CalendarEvent> = events.filter { it.occursOn(day) }.sortedWith(CalendarEvent.ORDER)

    /** What there is to do on [day], what is left first. On [today] also what was left undone before it, so nothing is lost with its day; done late, it shows on the day it was done too. */
    fun todos(events: List<CalendarEvent>, day: Int, today: Int): List<CalendarEvent> =
        events.filter { it.todo && (it.day == day || day == today && it.day < today && !it.done || it.day < day && it.doneOn == day) }.sortedWith(compareBy<CalendarEvent> { it.done }.thenBy { it.day }.then(CalendarEvent.ORDER))

    /** [event] ticked [today], or not any more. */
    fun ticked(event: CalendarEvent, done: Boolean, today: Int): CalendarEvent = event.copy(doneOn = if (done) today else -1)

    /** The calendar notebooks of [year], the oldest first: two devices can have made one each. */
    fun calendars(notebooks: List<Notebook>, year: Int): List<Notebook> = notebooks.filter { it.calendar == year && it.deletedAt == 0L }.sortedWith(OLDEST)

    /** The calendar notebook of [year] that is written in. */
    fun of(notebooks: List<Notebook>, year: Int): Notebook? = calendars(notebooks, year).firstOrNull()

    /** Where a page stands in its calendar: a month's sheet before the days of the month, a week's before its days. */
    private fun place(page: NotebookPage): Int = if (page.day > 0) page.day * 2 else MonthSheet.of(page.template)?.let { CalendarDays.of(it.year, it.month, 1) * 2 - 1 } ?: WeekSheet.of(page.template)?.let { it.start * 2 - 1 } ?: 0

    /** [page] put in its place in the calendar of [year], made when there is none; and that calendar's id. */
    internal fun add(notebooks: List<Notebook>, year: Int, page: NotebookPage, title: (Int) -> String): Pair<List<Notebook>, String> {
        val book = of(notebooks, year) ?: return Notebook(title = title(year), calendar = year, pages = listOf(page)).let { listOf(it) + notebooks to it.id }
        val at = book.pages.indexOfFirst { place(it) > place(page) }.let { if (it < 0) book.pages.size else it }
        return notebooks.map { if (it.id == book.id) it.copy(updatedAt = nowMillis(), pages = it.pages.toMutableList().apply { add(at, page) }) else it } to book.id
    }

    /** The day's own page, made when there is none: the notes to save and where it is. [title] names a new calendar notebook. */
    fun openDay(notebooks: List<Notebook>, day: Int, title: (Int) -> String, page: NotebookPage = NotebookPage()): Triple<List<Notebook>, String, String> {
        pages(notebooks)[day]?.firstOrNull { it.own }?.let { return Triple(notebooks, it.notebookId, it.pageId) }
        val added = page.copy(day = day)
        return add(notebooks, CalendarDays.date(day).year, added, title).let { (notes, book) -> Triple(notes, book, added.id) }
    }

    /** [event] added, or put in the place of the one with its id wherever that is. */
    fun save(notebooks: List<Notebook>, event: CalendarEvent, title: (Int) -> String, page: NotebookPage = NotebookPage()): List<Notebook> {
        val clean = event.copy(title = event.title.trim().take(CalendarEvent.MAX_TITLE), edited = nowMillis())
        if (notebooks.any { note -> note.deletedAt == 0L && note.events.any { it.id == event.id } }) return change(notebooks, event.id) { clean }
        val year = CalendarDays.date(event.day).year
        val made = if (of(notebooks, year) != null) notebooks else openDay(notebooks, event.day, title, page).first
        val book = of(made, year) ?: return made
        return made.map { if (it.id == book.id) it.copy(updatedAt = nowMillis(), events = it.events + clean) else it }
    }

    fun delete(notebooks: List<Notebook>, id: String): List<Notebook> = change(notebooks, id) { null }

    private fun change(notebooks: List<Notebook>, id: String, with: (CalendarEvent) -> CalendarEvent?) = notebooks.map { note ->
        if (note.deletedAt > 0 || note.events.none { it.id == id }) note
        else note.copy(updatedAt = nowMillis(), events = note.events.mapNotNull { if (it.id == id) with(it) else it })
    }

    /** The page put on [day], or taken off the calendar (0). */
    fun mark(notebook: Notebook, pageId: String, day: Int): Notebook =
        notebook.copy(updatedAt = nowMillis(), pages = notebook.pages.map { if (it.id == pageId) it.copy(day = CalendarDays.stored(day)) else it })
}
