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

    private fun find(test: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        fun look(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? = if (node == null || test(node)) node else (0 until node.childCount).firstNotNullOfOrNull { look(node.getChild(it)) }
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
    private fun picture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("pictures") != "true") return
        Thread.sleep(700)
        File(context.cacheDir, "translate-cal-$name.png").outputStream().use { instrumentation.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun title(year: Int) = "Calendar $year"
    private fun events() = CalendarNotes.events(notes)

    private fun calendar(test: () -> Unit) = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
        val words = calendarWords(context, Locale.US)
        scenario.onActivity { activity -> activity.setContent {
            val preferences = HomePreferences(profession = "other")
            FolioTheme(preferences, dark) { Box(Modifier.fillMaxSize().background(FolioColors.Background).semantics { testTagsAsResourceId = true }, contentAlignment = Alignment.Center) {
                Box(width?.let { Modifier.size(it.dp, 720.dp) } ?: Modifier.fillMaxSize()) {
                    NotebookHome(notebooks = emptyList(), settings = LibrarySettings(folders = listOf(NoteFolder(id = "f", name = "Biology", exam = today + 9))), isSaving = false, onSettingsChange = {}, onImport = {},
                        onOpen = {}, onCreate = { _, _, _, _, _, _, _, _ -> }, onTrash = { _, _ -> }, onFavorite = {}, onMove = { _, _ -> }, thumbnail = { _, _ -> }, onRename = { _, _ -> }, onCopy = {}, onExport = { _, _ -> },
                        preferences = preferences, calendar = CalendarHost(today, events(), CalendarNotes.pages(notes), words,
                            onSave = { notes = CalendarNotes.save(notes, it, ::title) }, onDelete = { notes = CalendarNotes.delete(notes, it) },
                            onWrite = { day -> CalendarNotes.openDay(notes, day, ::title).let { (all, _, page) -> notes = all; opened = page } }, onOpenPage = { opened = it.pageId },
                            pagePreview = { page, modifier -> notes.first { it.id == page.notebookId }.pages.firstOrNull { it.id == page.pageId }?.let { NotebookPageThumbnail(it, modifier, bordered = false) } },
                            asked = asked, onAskedShown = { asked = null }))
                }
            } }
        } }
        tap("nav-calendar"); await("the month") { tag("calendar-day-$today") != null }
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
        tap("calendar-day-$today"); tap("segment-day"); tap("calendar-bell-0")
        await("the reminder") { events().single().remind == 0 }
        tap("calendar-event-0"); await("the window") { text("Delete") != null }
        text("Delete")!!.let { node -> generateSequence(node) { it.parent }.first { it.isClickable }.performAction(AccessibilityNodeInfo.ACTION_CLICK) }
        await("nothing left") { events().isEmpty() && tag("calendar-event-0") == null }
    }

    @Test fun aDayIsWrittenOnAPageOfItsOwn() = calendar {
        tap("calendar-day-${today + 1}")
        await("the chosen day under its month") { find { it.text?.toString() == "Thursday, January 14" } != null }
        tap("segment-day"); tap("calendar-write")
        await("its page") { opened != null }
        assertEquals(today + 1, notes.single().pages.single { it.id == opened }.day)
        val page = opened; opened = null
        tap("calendar-write"); await("the same page") { opened != null }
        assertEquals(page, opened)
    }

    @Test fun theArrowsTurnAndTodayComesBack() = calendar {
        fun heading() = tag("calendar-heading")?.text?.toString()
        assertEquals("January 2027", heading()); assertNull("Today is here", tag("calendar-today"))
        tap("home-calendar-previous"); await("December") { heading() == "December 2026" }
        tap("calendar-today"); await("January") { heading() == "January 2027" }
        tap("segment-year"); await("the year") { heading() == "2027" }
        tap("calendar-month-2"); await("February") { heading() == "February 2027" }
        asked = today + 9
        await("the day of the reminder") { heading() == "Friday, January 22" }
        assertNotNull(find { it.text?.toString() == "Exam: Biology" }); assertNull("Asked once", asked)
    }

    @Test fun everyViewFitsATabletAndAPhoneInBothThemes() {
        val ink = NotebookPage(day = today, strokes = List(9) { row -> InkStroke("Pen", 0xFF1E2B28.toInt(), 2.4f, List(40) { InkPoint(.12f + it * .018f, .1f + row * .06f + .008f * kotlin.math.sin(it * 1.3f + row), .5f, it * 10L) }) })
        var all = listOf(Notebook(title = "Calendar 2027", calendar = 2027, pages = listOf(ink)), Notebook(title = "Physics", pages = listOf(ink.copy(id = "physics", day = today + 1))))
        for (event in listOf(CalendarEvent(day = today, title = "Dentist", minute = 9 * 60 + 30, remind = 60), CalendarEvent(day = today - 12, title = "Electricity bill", repeat = CalendarEvent.MONTH, remind = 1440),
            CalendarEvent(day = today - 5, title = "Class", minute = 600, repeat = CalendarEvent.WEEK), CalendarEvent(day = today, title = "Lunch with everybody from the old office", minute = 13 * 60),
            CalendarEvent(day = today, title = "Gym", minute = 18 * 60), CalendarEvent(day = today, title = "Call home", minute = 20 * 60))) all = CalendarNotes.save(all, event, ::title)
        notes = all
        calendar {
            for ((name, wide, night) in listOf(Triple("tablet", null, false), Triple("phone", 360, false), Triple("phone-dark", 360, true), Triple("dark", null, true))) {
                width = wide; dark = night; Thread.sleep(800)
                for (view in listOf("year", "month", "week", "day")) {
                    tap("segment-$view")
                    await(view) { tag("calendar-heading") != null }
                    val add = Rect().also(tag("calendar-add")!!::getBoundsInScreen)
                    assertTrue("the button is whole", add.width() >= 48 * context.resources.displayMetrics.density - 1)
                    picture("$name-$view")
                    if (view == "day" && !night) { tap("calendar-event-0"); await("the event") { text("Delete") != null }; picture("$name-event"); instrumentation.uiAutomation.performGlobalAction(1); await("closed") { text("Delete") == null } }
                    if (view == "month") assertEquals("Six weeks", 42, (today - 20..today + 40).count { tag("calendar-day-$it") != null })
                }
            }
        }
    }
}
