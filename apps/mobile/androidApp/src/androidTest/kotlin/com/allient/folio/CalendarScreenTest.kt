package com.allient.folio

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.allient.folio.home.CalendarHost
import com.allient.folio.home.HomePreferences
import com.allient.folio.home.LibrarySettings
import com.allient.folio.home.NoteFolder
import com.allient.folio.home.NotebookHome
import com.allient.folio.home.OutsideHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Locale

/** The calendar tab over a library in memory: nothing of the person's is touched. With `-e pictures true` each view is saved as a picture. */
@RunWith(AndroidJUnit4::class)
class CalendarScreenTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val today = CalendarDays.of(2027, 1, 13)
    private var notes by mutableStateOf(listOf<Notebook>())
    private var asked by mutableStateOf<Int?>(null)
    private var width by mutableStateOf<Int?>(null)
    private var dark by mutableStateOf(false)
    private var opened: String? = null
    private var book: String? = null
    private var worked by mutableStateOf(mapOf<Int, List<DayNote>>())
    private var read by mutableStateOf(mapOf<Int, List<DayBook>>())
    private var memo by mutableStateOf(false)
    private var outside by mutableStateOf<OutsideHost?>(null)
    private var exams by mutableStateOf(mapOf("f" to today + 9))
    private var shown: Pair<String, Boolean>? = null

    private fun find(test: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        fun look(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? = if (node == null || test(node)) node else (0 until node.childCount).firstNotNullOfOrNull { look(node.getChild(it)) }
        // The tree as it is now: the one the framework keeps can miss what a tab just brought.
        if (android.os.Build.VERSION.SDK_INT >= 34) instrumentation.uiAutomation.clearCache()
        // Before Android 14 the cache is emptied when the service's settings are set.
        else instrumentation.uiAutomation.run { serviceInfo = serviceInfo }
        return look(instrumentation.uiAutomation.rootInActiveWindow)
    }
    private fun tag(tag: String) = find { it.viewIdResourceName == tag }
    private fun text(text: String) = find { it.text?.toString() == text }
    private fun await(what: String, check: () -> Boolean) { repeat(100) { if (check()) return; Thread.sleep(50) }; throw AssertionError(what) }
    private fun tap(what: String, node: () -> AccessibilityNodeInfo?) {
        var at: Rect? = null
        await(what) { val before = at; at = node()?.let { Rect().also(it::getBoundsInScreen) }; at != null && at == before }
        val start = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, at!!.exactCenterX(), at!!.exactCenterY(), 0)
            .let { it.source = InputDevice.SOURCE_TOUCHSCREEN; instrumentation.uiAutomation.injectInputEvent(it, true); it.recycle() }
    }
    private fun tap(tag: String) = tap(tag) { tag(tag) }
    /** A finger pulling the list up from the bottom of what shows of it. */
    private fun drag(tag: String) {
        val box = Rect().also(tag(tag)!!::getBoundsInScreen); val start = SystemClock.uptimeMillis()
        for (step in 0..10) MotionEvent.obtain(start, SystemClock.uptimeMillis(), if (step == 0) MotionEvent.ACTION_DOWN else if (step == 10) MotionEvent.ACTION_UP else MotionEvent.ACTION_MOVE, box.exactCenterX(), box.bottom - 30f - box.height() * .06f * step, 0)
            .let { it.source = InputDevice.SOURCE_TOUCHSCREEN; instrumentation.uiAutomation.injectInputEvent(it, true); it.recycle(); Thread.sleep(16) }
        Thread.sleep(300)
    }
    private fun picture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("pictures") != "true") return
        Thread.sleep(700)
        File(context.cacheDir, "translate-cal-$name.png").outputStream().use { instrumentation.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private var hand: CalendarPen? = null
    private fun touch(tool: Int, vararg points: Pair<Float, Float>, hold: Long = 0) {
        val start = SystemClock.uptimeMillis()
        fun send(action: Int, x: Float, y: Float) = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, 1, arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = tool }),
            arrayOf(MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = .7f; size = .1f }), 0, 0, 1f, 1f, 0, 0, if (tool == MotionEvent.TOOL_TYPE_STYLUS) InputDevice.SOURCE_STYLUS else InputDevice.SOURCE_TOUCHSCREEN, 0)
            .let { instrumentation.uiAutomation.injectInputEvent(it, true); it.recycle() }
        send(MotionEvent.ACTION_DOWN, points[0].first, points[0].second); Thread.sleep(hold)
        for ((a, b) in points.toList().zipWithNext()) for (step in 1..8) { send(MotionEvent.ACTION_MOVE, a.first + (b.first - a.first) * step / 8, a.second + (b.second - a.second) * step / 8); Thread.sleep(12) }
        send(MotionEvent.ACTION_UP, points.last().first, points.last().second)
    }
    private fun box(tag: String) = Rect().also { await(tag) { tag(tag) != null }; tag(tag)!!.getBoundsInScreen(it) }
    private fun click(text: String) = text(text)!!.let { node -> generateSequence(node) { it.parent }.first { it.isClickable }.performAction(AccessibilityNodeInfo.ACTION_CLICK) }
    private fun type(words: String) { await("a field") { find { it.isEditable } != null }; find { it.isEditable }!!.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, words) }) }
    private fun title(year: Int) = "Calendar $year"
    private fun events() = CalendarNotes.events(notes)

    private fun calendar(test: () -> Unit) = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
        val words = calendarWords(context, Locale.US)
        scenario.onActivity { activity -> activity.setContent {
            hand = rememberCalendarPen()
            val preferences = HomePreferences(profession = "other")
            FolioTheme(preferences, dark) { Box(Modifier.fillMaxSize().background(FolioColors.Background).semantics { testTagsAsResourceId = true }, contentAlignment = Alignment.Center) {
                Box(width?.let { Modifier.size(it.dp, 720.dp) } ?: Modifier.fillMaxSize()) {
                    NotebookHome(notebooks = emptyList(), settings = LibrarySettings(folders = listOf(NoteFolder(id = "f", name = "Biology", exam = exams["f"] ?: 0))), isSaving = false, onSettingsChange = { all -> exams = all.folders.associate { it.id to it.exam } }, onImport = {},
                        onOpen = {}, onCreate = { _, _, _, _, _, _, _, _ -> }, onTrash = { _, _ -> }, onFavorite = {}, onMove = { _, _ -> }, thumbnail = { _, _ -> }, onRename = { _, _ -> }, onCopy = {}, onExport = { _, _ -> },
                        preferences = preferences, calendar = CalendarHost(today, events(), CalendarNotes.pages(notes), words,
                            onSave = { notes = CalendarNotes.save(notes, it, ::title) }, onDelete = { notes = CalendarNotes.delete(notes, it) },
                            onWrite = { day -> CalendarNotes.openDay(notes, day, ::title).let { (all, _, page) -> notes = all; opened = page } }, onOpenPage = { opened = it.pageId },
                            pagePreview = { page, modifier -> notes.firstOrNull { it.id == page.notebookId }?.pages?.firstOrNull { it.id == page.pageId }?.let { NotebookPageThumbnail(it, modifier, bordered = false) } },
                            hourPen = if (memo) { squares, hour, day, modifier, onTap, content -> HourPen(notes, { notes }, { notes = it }, squares, hour, day, hand!!, modifier, ::title, onTap, content) } else null,
                            onMove = { before, after, from, to, ink -> val had = notes; val then = HourInk.drag(had, before, after, from, to, ink, ::title); notes = then; { notes = HourInk.undrag(notes, had, then, before, ::title) } },
                            written = { day, minute -> HourInk.near(notes, day, minute).takeIf { it.isNotEmpty() }?.let { com.allient.folio.home.HandWritten(HourInk.begins(it)) { "By hand" } } },
 onHours = HourInk.days(notes), asked = asked, onAskedShown = { asked = null }, notes = worked, books = read, onOpenBook = { book = it }, clock = { "4:05 PM" },
                            memo = if (memo) { day, modifier -> Box(modifier.background(FolioColors.Surface).semantics { contentDescription = "memo of $day" }) } else null, outside = outside))
                }
            } }
        } }
        tap("nav-calendar"); await("the month") { tag("calendar-day-$today") != null }
        assertTrue("What was done is first", box("segment-activity").left < box("segment-events").left)
        tap("segment-events")
        test()
    }

    @Test fun anEventIsMadeRemindedOfChangedAndDeleted() = calendar {
        tap("calendar-add")
        await("the window") { find { it.isEditable } != null }
        find { it.isEditable }!!.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "Dentist") })
        await("the words") { text("Dentist") != null }
        text("Save")!!.let { node -> generateSequence(node) { it.parent }.first { it.isClickable }.performAction(AccessibilityNodeInfo.ACTION_CLICK) }
        await("the event") { events().map { it.title to it.day } == listOf("Dentist" to today) }
        await("on its day") { tag("calendar-day-$today")?.contentDescription?.contains("Dentist") == true }
        tap("calendar-day-$today"); tap("calendar-bell-0")
        await("the reminder") { events().single().remind == 0 }
        tap("calendar-event-0"); await("the window") { text("Delete") != null }
        text("Delete")!!.let { node -> generateSequence(node) { it.parent }.first { it.isClickable }.performAction(AccessibilityNodeInfo.ACTION_CLICK) }
        await("nothing left") { events().isEmpty() && tag("calendar-event-0") == null }
    }

    @Test fun aDayIsWrittenOnAPageOfItsOwn() = calendar {
        tap("calendar-day-${today + 1}")
        await("the chosen day under its month") { find { it.text?.toString() == "Thursday, January 14" } != null }
        tap("calendar-write")
        await("its page") { opened != null }
        assertEquals(today + 1, notes.single().pages.single { it.id == opened }.day)
        val page = opened; opened = null
        tap("calendar-write"); await("the same page") { opened != null }
        assertEquals(page, opened)
    }

    @Test fun theWeekBeginsWhereThePersonSays() {
        assertEquals(listOf("Sunday", "Saturday", "Monday"), listOf(6, 5, 0).map { calendarWords(context, Locale.US, it).let { words -> words.weekdayName(words.firstWeekday) } })
        assertEquals("the device's own", calendarWords(context, Locale.US).firstWeekday, calendarWords(context, Locale.US, com.allient.folio.home.WEEK_OF_DEVICE).firstWeekday)
    }

    /** To-dos are written by hand on the day's page; those typed in an older version stay under the events. */
    @Test fun aToDoTypedBeforeIsStillThereToTick() {
        notes = CalendarNotes.save(emptyList(), CalendarEvent("late", today - 3, "Pay the bill", todo = true), ::title)
        calendar {
            await("what is late shows today") { text("Pay the bill") != null }
            assertNull("no list of its own", tag("segment-todo")); assertNull("nothing to type in", find { it.isEditable })
            await("it is counted") { find { it.contentDescription?.toString() == "Events 1" } != null }
            fun tick(what: String, done: () -> Boolean) { repeat(3) { if (tag("calendar-tick-0") == null) drag("calendar-panel") }; tap("calendar-tick-0"); await(what, done) }
            tick("done, on the day it was") { events().single().let { it.doneOn == today && it.day == today - 3 } }
            await("none left") { find { it.contentDescription?.toString() == "Events" } != null }
            tick("taken back, it is due when it was") { events().single().let { !it.done && it.day == today - 3 } }
            tap("calendar-day-${today + 1}"); await("nothing there") { text("Pay the bill") == null }
        }
    }

    @Test fun theMemoWrittenOnADayIsAmongWhatWasDone() {
        notes = CalendarNotes.openDay(emptyList(), today, ::title).first; val page = notes.single().pages.single { it.day == today }.id
        memo = true
        calendar {
            tap("segment-activity"); await("an empty page is nothing done") { text("Nothing on this day yet.") != null }; assertNull(tag("calendar-memo-done"))
            notes = notes.map { note -> note.copy(pages = note.pages.map { if (it.id == page) it.copy(strokes = listOf(InkStroke("Pen", 0, 2f, listOf(InkPoint(.1f, .1f, .5f), InkPoint(.3f, .1f, .5f))))) else it }) }
            await("the memo at once") { tag("calendar-memo-done") != null && find { it.contentDescription?.toString() == "Activity 1" } != null }
            tap("calendar-memo-done"); await("its page") { opened == page }
        }
    }

    @Test fun aDayShowsWhatWasWorkedOnAndReadAndOpensIt() {
        val physics = Notebook(id = "n", title = "Physics", pages = List(3) { NotebookPage(id = "p$it") })
        notes = listOf(physics)
        worked = mapOf(today to List(7) { DayNote(if (it == 0) "n" else "n$it", "p2", if (it == 0) "Physics" else "Note $it", 0, if (it == 0) listOf(WorkedPage("p0", 1), WorkedPage("p2", 3)) else emptyList(), made = it == 0) })
        read = mapOf(today to listOf(DayBook("b", "Moby Dick", 0, 25 * 60_000L)))
        memo = true
        calendar {
            await("the day says so") { tag("calendar-day-$today")?.contentDescription?.let { "Notes worked on: 7" in it && "Books read: 1" in it } == true }
            tap("segment-activity")
            await("the note, when and how much") { text("4:05 PM · 2 pages · New") != null }
            assertNotNull("The memo of the chosen day", find { it.contentDescription?.toString() == "memo of $today" })
            tap("calendar-note-n"); await("the last page") { opened == "p2" }
            tap("calendar-edited-p0"); await("the page that was tapped") { opened == "p0" }
            // Beside the memo there is room for a few; the rest is a scroll away.
            fun down(to: String) = await(to) { tag(to) != null || run { drag("calendar-panel"); false } }
            down("calendar-note-n6"); down("calendar-book-b")
            tap("calendar-day-${today + 1}"); await("the memo of the other day") { find { it.contentDescription?.toString() == "memo of ${today + 1}" } != null }
            assertNull(tag("calendar-note-n"))
            tap("calendar-day-$today"); worked = emptyMap()
            tap("calendar-book-b"); await("the book") { book == "b" }
            width = 400; await("a phone opens the page instead") { (tag("calendar-write") != null || run { if (tag("calendar-panel") != null) drag("calendar-panel"); false }) && find { it.contentDescription?.toString() == "memo of $today" } == null }
        }
    }

    /** A calendar from outside: one event all day, one at an hour. */
    private fun outsideHost(blocked: Boolean = false): OutsideHost {
        val school = OutsideCalendar("a/1", "University", 0xFF7A4FC9.toInt()); val far = OutsideCalendar("device/1", "Personal", 0xFFDF7D00.toInt(), shown = false)
        return OutsideHost(mapOf(today to listOf(OutsideLine(OutsideEvent("a/1", "Holiday", "", true, today.toLong(), today + 1L), -1, -1), OutsideLine(OutsideEvent("a/1", "Final exam", "Main hall", false, 0, 1), 14 * 60, 16 * 60))),
            device = true, deviceCalendars = listOf(far), blocked = blocked, accounts = listOf(CalendarAccount("a", "me@example.com", listOf(school), 1)), reading = false,
            onDevice = {}, onOpenSettings = {}, onShow = { id, on -> shown = id to on }, onAdd = { _, _, _, done -> done(CalendarProblem.Password) }, onRemove = {}, onRefresh = {}, onSeen = {}, visit = 0)
    }
    private fun tapText(words: String) = tap(words) { text(words) }

    @Test fun anEventFromOutsideIsShownAndMakesAnExamDay() {
        notes = CalendarNotes.save(emptyList(), CalendarEvent(id = "e", day = today, title = "Dentist", minute = 9 * 60), ::title); outside = outsideHost()
        calendar {
            assertTrue(tag("calendar-day-$today")!!.contentDescription.contains("Holiday, Dentist, Final exam"))
            await("it is in sight") { text("Final exam") != null || run { drag("calendar-panel"); false } }; tapText("Final exam")
            await("its window") { text("Main hall") != null && text("University") != null }
            assertNull("it cannot be changed", text("Delete"))
            tapText("Exam day of"); tapText("Biology")
            await("the exam moved to this day") { exams["f"] == today }
            tap("the close button") { find { it.contentDescription?.toString() == "Close" } }
            await("the exam on the day") { text("Exam: Biology") != null }
        }
        assertEquals("nothing of it is written into the notes", listOf("Dentist"), events().map { it.title })
    }

    @Test fun anExamChosenForAnEventIsSavedWithItAndNotBefore() {
        notes = CalendarNotes.save(emptyList(), CalendarEvent(id = "e", day = today, title = "Physics test"), ::title)
        calendar {
            fun choose() { tap("calendar-event-0"); tapText("Exam day of"); tapText("Biology"); await("it is chosen") { text("Choose a folder") == null && text("Biology") != null } }
            choose(); tap("the close button") { find { it.contentDescription?.toString() == "Close" } }
            await("the window is gone") { text("Save") == null }
            assertEquals("closed without saving", today + 9, exams["f"])
            choose(); tapText("Save")
            await("the exam") { exams["f"] == today }
        }
    }

    @Test fun theCalendarsAreChosenAndARefusedPasswordSaysSo() {
        outside = outsideHost()
        calendar {
            tap("home-calendar-calendars"); tapText("Personal")
            await("the calendar is shown") { shown == "device/1" to true }
            tapText("Add an account")
            await("the fields") { find { it.isPassword } != null }
            fun fill(words: String, node: () -> AccessibilityNodeInfo?) = node()!!.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, words) })
            fill("me@example.com") { find { it.isEditable && !it.isPassword } }; fill("secret") { find { it.isPassword } }
            await("it can connect") { text("Connect")?.let { node -> generateSequence(node) { it.parent }.first { it.isClickable }.isEnabled } == true }
            tapText("Connect")
            await("why not") { find { it.text?.startsWith("The user name or the password was not accepted") == true } != null }
        }
    }

    @Test fun theArrowsTurnAndTodayComesBack() = calendar {
        fun heading() = tag("calendar-heading")?.text?.toString()
        assertEquals("January 2027", heading()); assertNull("Today is here", tag("calendar-today"))
        tap("home-calendar-previous"); await("December") { heading() == "December 2026" }
        tap("calendar-today"); await("January") { heading() == "January 2027" }
        tap("segment-year"); await("the year") { heading() == "2027" }
        tap("calendar-month-2"); await("February") { heading() == "February 2027" }
        asked = today + 9
        await("the day of the reminder") { heading() == "January 2027" && text("Friday, January 22") != null }
        assertNotNull(find { it.text?.toString() == "Exam: Biology" }); assertNull("Asked once", asked)
    }

    /** An instant of [day], for a person whose clock is that of 1970. */
    private fun at(day: Int, hour: Int, minute: Int = 0) = (day * 1_440L + hour * 60 + minute) * 60_000

    @Test fun aWeekAndADayShowWhatWasPlannedAndDoneByHours() {
        notes = CalendarNotes.save(emptyList(), CalendarEvent("class", today, "Class", 9 * 60, length = 90), ::title)
        worked = mapOf(today to listOf(DayNote("n", "p2", "Physics", at(today, 10, 40), times = listOf(Stretch(at(today, 9, 10), at(today, 10, 40))))))
        read = mapOf(today + 1 to listOf(DayBook("b", "Moby Dick", at(today + 1, 10), 25 * 60_000L)))
        calendar {
            tap("segment-week"); await("seven days") { (today - 7..today + 7).count { tag("calendar-week-$it") != null } == 7 }
            await("the class") { tag("calendar-block-class")?.contentDescription == "Class, 9:00 AM – 10:30 AM" }
            assertEquals("Physics, 9:10 AM – 10:40 AM", tag("calendar-done-n")!!.contentDescription)
            tap("calendar-done-b"); await("the book") { book == "b" }
            tap("calendar-week-$today"); await("the day") { tag("calendar-heading")?.text?.toString() == "Wednesday, January 13" }
            tap("calendar-done-n"); await("the note") { opened == "p2" }
            // Planned on one side, done on the other.
            assertTrue(Rect().also(tag("calendar-block-class")!!::getBoundsInScreen).right <= Rect().also(tag("calendar-done-n")!!::getBoundsInScreen).left)
            tap("home-calendar-next"); await("the next day") { tag("calendar-heading")?.text?.toString() == "Thursday, January 14" }
            // A free hour: under the first line of the plan.
            tap("home-calendar-hours-add"); await("the window") { find { it.isEditable } != null && text("9:00 AM") != null && text("10:00 AM") != null }
            find { it.isEditable }!!.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "Lab") })
            await("the words") { text("Lab") != null }
            text("Save")!!.let { node -> generateSequence(node) { it.parent }.first { it.isClickable }.performAction(AccessibilityNodeInfo.ACTION_CLICK) }
            await("an hour of it") { events().any { it.title == "Lab" && it.day == today + 1 && it.minute == 540 && it.length == 60 } }
        }
    }

    /** Notes worked on close together are one block that can be read, and a tap lists them. */
    @Test fun whatWasDoneCloseTogetherIsListed() {
        worked = mapOf(today to List(4) { DayNote("n$it", "p$it", "Note $it", at(today, 9, 20), times = listOf(Stretch(at(today, 9, 5 * it), at(today, 9, 5 * it + 3)))) })
        calendar {
            for (view in listOf("week", "day")) {
                tap("segment-$view"); await("one block") { tag("calendar-done-several-$today-540")?.contentDescription == "Note 0, Note 1, Note 2, Note 3, 9:00 AM – 9:18 AM" }
                opened = null; tap("calendar-done-several-$today-540"); tapText("Note 3"); await("the note") { opened == "p3" }
            }
        }
    }

    @Test fun aTimeTypedWithTheNameIsSetAndADeletedEventComesBack() = calendar {
        tap("calendar-add"); type("Dentist 3pm"); await("the time") { text("3:00 PM") != null }
        click("Save"); await("the event") { events().singleOrNull()?.let { it.title == "Dentist" && it.minute == 15 * 60 && it.length == 60 } == true }
        tap("calendar-event-0"); await("the window") { text("Delete") != null }; click("Delete")
        await("gone") { events().isEmpty() && text("Undo") != null }
        click("Undo"); await("back") { events().singleOrNull()?.title == "Dentist" }
    }

    /** The pen writes on an hour, over an event too; a finger there makes an event of it, scrolls, and drags one with its writing. */
    @Test fun thePenWritesOnTheHoursAndAFingerDoesTheRest() {
        memo = true
        notes = CalendarNotes.save(emptyList(), CalendarEvent("walk", today, "Walk", minute = 9 * 60, length = 60), ::title)
        val pen = MotionEvent.TOOL_TYPE_STYLUS; val finger = MotionEvent.TOOL_TYPE_FINGER
        fun ink() = notes.flatMap { it.pages }.filter { WeekSheet.of(it.template) != null }.flatMap { it.strokes }
        fun minute(stroke: InkStroke) = (stroke.points[0].y - WeekSheet.TOP) / WeekSheet.HOUR * 60
        calendar {
            tap("segment-day"); val walk = box("calendar-block-walk"); val hour = walk.height() / .97f; Thread.sleep(400)
            val x = walk.left + 20f; val y = walk.exactCenterY() + hour * .2f
            touch(pen, x to y, x + 60 to y + 10); await("over the event") { ink().size == 1 }
            assertTrue("nothing opened", find { it.isEditable } == null); assertEquals(9 * 60 + 42f, minute(ink()[0]), 6f)
            touch(pen, x to y + hour * 2, x + 60 to y + hour * 2 + 8); await("on a free hour") { ink().size == 2 }
            assertEquals(11 * 60 + 42f, minute(ink()[1]), 6f)
            Thread.sleep(900) // The hand that wrote is not a finger that taps.
            touch(finger, x + 20 to y + hour * 2); await("its name as written") { text("By hand") != null }
            click("Save"); await("an event at the half hour it was written at") { events().any { it.title == "By hand" && it.minute == 11 * 60 + 30 } }
            Thread.sleep(500)
            // The first one is held and dragged an hour later, with what is written on it.
            touch(finger, walk.exactCenterX() to walk.exactCenterY(), walk.exactCenterX() to walk.exactCenterY() + hour, hold = 700)
            await("moved") { events().first { it.id == "walk" }.minute == 10 * 60 }; assertEquals(10 * 60 + 42f, minute(ink()[0]), 6f)
            await("the way back") { text("Undo") != null }; click("Undo")
            await("back") { events().first { it.id == "walk" }.minute == 9 * 60 }; assertEquals(9 * 60 + 42f, minute(ink()[0]), 6f)
            tap("segment-week"); val again = box("calendar-block-walk"); Thread.sleep(400)
            assertNotNull("the day's card under the week", tag("calendar-panel"))
            tap("calendar-week-${today + 1}"); await("another day is chosen, and its page") { text("Thursday, January 14") != null && find { it.contentDescription?.toString() == "memo of ${today + 1}" } != null }
            tap("calendar-week-$today"); await("back") { text("Wednesday, January 13") != null }; Thread.sleep(900)
            touch(pen, again.left + 10f to again.exactCenterY() + hour * 1, again.left + 50f to again.exactCenterY() + hour * 1); await("in the week too") { ink().size == 3 }
            assertEquals(today, HourInk.read(notes, HourSquares(today, 1, 2f)).last().day); assertEquals(10 * 60 + 30f, minute(ink()[2]), 6f)
        }
    }

    /** In a week, work done during an event stands beside it; all that is written across the event still goes with it. */
    @Test fun whatWasDoneMeanwhileDoesNotSplitTheWritingOfAnEvent() {
        memo = true
        val squares = HourSquares(today, 1, 2f)
        val lines = List(4) { at -> InkStroke("Pen", 0xFF232927.toInt(), 2f, List(3) { InkPoint((.1f + at * .5f + it * .1f) / squares.across, 9.4f / (squares.across * WeekSheet.ASPECT), .5f) }) }
        notes = HourInk.write(CalendarNotes.save(emptyList(), CalendarEvent("walk", today, "Walk", minute = 9 * 60, length = 60), ::title), squares, emptyList(), lines, ::title).first
        worked = mapOf(today to listOf(DayNote("n", "p2", "Physics", at(today, 9, 50), times = listOf(Stretch(at(today, 9, 10), at(today, 9, 50))))))
        calendar {
            tap("segment-week"); val walk = box("calendar-block-walk"); Thread.sleep(400)
            touch(MotionEvent.TOOL_TYPE_FINGER, walk.exactCenterX() to walk.exactCenterY(), walk.exactCenterX() to walk.exactCenterY() + walk.height() / .97f, hold = 700)
            await("moved") { events().single().minute == 10 * 60 }
            val at = notes.flatMap { it.pages }.filter { WeekSheet.of(it.template) != null }.flatMap { it.strokes }.map { ((it.points[0].y - WeekSheet.TOP) / WeekSheet.HOUR).toInt() }
            assertEquals(listOf(10, 10, 10, 10), at)
        }
    }

    @Test fun everyViewFitsATabletAndAPhoneInBothThemes() {
        val ink = NotebookPage(day = today, strokes = List(9) { row -> InkStroke("Pen", 0xFF1E2B28.toInt(), 2.4f, List(40) { InkPoint(.12f + it * .018f, .1f + row * .06f + .008f * kotlin.math.sin(it * 1.3f + row), .5f, it * 10L) }) })
        var all = listOf(Notebook(title = "Calendar 2027", calendar = 2027, pages = listOf(ink)), Notebook(title = "Physics", pages = listOf(ink.copy(id = "physics", day = today + 1))))
        for (event in listOf(CalendarEvent(day = today, title = "Dentist", minute = 9 * 60 + 30, remind = 60), CalendarEvent(day = today - 12, title = "Electricity bill", repeat = CalendarEvent.MONTH, remind = 1440),
            CalendarEvent(day = today - 5, title = "Class", minute = 600, repeat = CalendarEvent.WEEK, length = 90), CalendarEvent(day = today, title = "Lunch with everybody from the old office", minute = 13 * 60, length = 60),
            CalendarEvent(day = today, title = "Gym", minute = 18 * 60), CalendarEvent(day = today, title = "Call home", minute = 20 * 60))) all = CalendarNotes.save(all, event, ::title)
        notes = all
        worked = listOf(-9, -6, -5, -1, 0, 1).associate { today + it to List(1 + (it + 9) % 4) { n -> DayNote(all[1].id, "physics", listOf("Physics", "Lab report", "Meeting notes", "Ideas")[n], 0, listOf(WorkedPage("physics", 1)), made = n == 1, times = listOf(Stretch(at(today + it, 9 + 2 * n), at(today + it, 9 + 2 * n, 50)))) } }
        // An evening with one note after another.
        worked = worked + (today + 1 to List(6) { n -> DayNote(all[1].id + n, "physics", listOf("From memory: The universe", "Notes", "Math", "Ideas", "Notebook", "Trip")[n], 0, times = listOf(Stretch(at(today + 1, 15, 8 * n), at(today + 1, 15, 8 * n + 6)))) })
        read = listOf(today, today - 5).associateWith { listOf(DayBook("b", "Moby Dick", at(it, 13), 25 * 60_000L)) }
        calendar {
            for ((name, wide, night) in listOf(Triple("tablet", null, false), Triple("phone", 360, false), Triple("phone-dark", 360, true), Triple("dark", null, true))) {
                width = wide; dark = night; Thread.sleep(800)
                for (view in listOf("year", "month", "week", "day")) {
                    tap("segment-$view")
                    await(view) { tag("calendar-heading") != null }
                    picture("$name-$view")
                    if (view == "month" && !night) { tap("segment-events"); tap("calendar-event-0"); await("the event") { text("Delete") != null }; picture("$name-event"); instrumentation.uiAutomation.performGlobalAction(1); await("closed") { text("Delete") == null } }
                    if (view == "month") await("six weeks") { (today - 20..today + 40).count { tag("calendar-day-$it") != null } == 42 }
                }
            }
        }
    }
}
