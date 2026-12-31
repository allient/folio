package com.allient.folio

import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class CalendarRemindersTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val preferences get() = context.getSharedPreferences("calendar", Context.MODE_PRIVATE)
    private val manager get() = context.getSystemService(NotificationManager::class.java)
    private var before: Map<String, *> = emptyMap<String, Any>()

    private fun minute(text: String) = CalendarReminders.wallMinute(LocalDateTime.parse(text))
    private fun day(year: Int, month: Int, day: Int) = CalendarDays.of(year, month, day)
    private fun shown() = manager.activeNotifications.filter { it.id == 42 }.map { it.notification.extras.getString("android.title") }

    @Before fun keepTheirs() { before = preferences.all; preferences.edit().clear().commit(); manager.cancelAll() }
    @After fun putBack() {
        manager.cancelAll()
        preferences.edit().clear().apply { before.forEach { (key, value) -> if (value is String) putString(key, value) else if (value is Long) putLong(key, value) } }.commit()
        CalendarReminders.ring(context)
    }

    @Test fun eventsAreKeptAsTheyAre() {
        val events = listOf(CalendarEvent("a", 20_819, "Bill \"q\"", 600, 60, CalendarEvent.MONTH), CalendarEvent("b", 20_820, "Día libre", remind = 0))
        assertEquals(events, CalendarReminders.decode(CalendarReminders.encode(events.reversed())))
        assertTrue(CalendarReminders.decode("damaged").isEmpty())
    }

    @Test fun onlyWhatCameSinceTheLastTimeIsDueAndOncePerEvent() {
        val dentist = CalendarEvent("a", day(2027, 1, 10), "Dentist", 9 * 60, 60)
        val daily = CalendarEvent("b", day(2027, 1, 1), "Pill", 8 * 60, 0, CalendarEvent.DAY)
        fun due(from: String, to: String) = CalendarReminders.due(listOf(dentist, daily), minute(from), minute(to)).map { it.first.id to it.second }
        assertEquals(listOf("a" to day(2027, 1, 10), "b" to day(2027, 1, 10)), due("2027-01-10T07:59", "2027-01-10T08:00"))
        assertEquals("What was said at eight is not said again", emptyList<Any>(), due("2027-01-10T08:00", "2027-01-10T08:59"))
        assertEquals("After days off, a daily one is said once", listOf("b" to day(2027, 1, 6)), due("2027-01-02T09:00", "2027-01-06T09:00"))
    }

    @Test fun nineIsNineOnTheWallWhateverTheClocksDo() {
        val zone = ZoneId.of("Europe/Madrid")
        fun hour(text: String) = java.time.Instant.ofEpochMilli(CalendarReminders.instant(minute(text), zone)).toString()
        assertEquals("2027-03-27T08:00:00Z", hour("2027-03-27T09:00"))
        assertEquals("2027-03-28T07:00:00Z", hour("2027-03-28T09:00"))
        assertEquals("Half past two does not exist that night", "2027-03-28T01:30:00Z", hour("2027-03-28T02:30"))
    }

    @Test fun aReminderIsShownOnceAndAnOlderOneNotAtAll() {
        assumeTrue(StudyReminder.allowed(context))
        val now = CalendarReminders.wallMinute()
        val at = now + 2
        val event = CalendarEvent("a", (at / 1_440).toInt(), "Water the plants", (at % 1_440).toInt(), 0)
        val past = CalendarEvent("p", ((now - 60) / 1_440).toInt(), "This morning", ((now - 60) % 1_440).toInt(), 0)
        CalendarReminders.update(context, listOf(event, past))
        assertTrue("Nothing yet, and nothing for what was over when it was added", shown().isEmpty())
        CalendarReminders.ring(context, at)
        waitUntil { shown().isNotEmpty() }
        assertEquals(listOf("Water the plants"), shown())
        manager.cancelAll(); waitUntil { shown().isEmpty() }
        CalendarReminders.ring(context, at + 1); CalendarReminders.ring(context, at + 1)
        Thread.sleep(500); assertTrue(shown().isEmpty())
    }

    @Test fun aClockSetBackSaysNothingAgain() {
        assumeTrue(StudyReminder.allowed(context))
        val at = CalendarReminders.wallMinute() + 2
        fun daily(id: String, title: String, minute: Long) = CalendarEvent(id, (minute / 1_440).toInt(), title, (minute % 1_440).toInt(), 0, CalendarEvent.DAY)
        CalendarReminders.update(context, listOf(daily("a", "Pill", at)))
        CalendarReminders.ring(context, at); waitUntil { shown().isNotEmpty() }; assertEquals(listOf("Pill"), shown())
        manager.cancelAll(); waitUntil { shown().isEmpty() }
        // Five hours back, and that minute comes again; the next day it rings as always.
        CalendarReminders.ring(context, at - 300); CalendarReminders.ring(context, at); CalendarReminders.ring(context, at + 1)
        Thread.sleep(500); assertTrue(shown().isEmpty())
        CalendarReminders.ring(context, at + 1_440); waitUntil { shown().isNotEmpty() }; assertEquals(listOf("Pill"), shown())
    }

    @Test fun aMinuteThatComesTwiceIsTheOneAhead() {
        val zone = ZoneId.of("Europe/Madrid"); val half = minute("2027-10-31T02:30")
        val first = CalendarReminders.instant(half, zone)
        assertEquals("2027-10-31T00:30:00Z", java.time.Instant.ofEpochMilli(first).toString())
        assertEquals(first + 3_600_000, CalendarReminders.instant(half, zone, first + 1))
    }

    @Test fun aNewListForgetsTheOldOne() {
        val far = CalendarEvent("a", day(2150, 1, 1), "Far", remind = 0)
        CalendarReminders.update(context, listOf(far, far.copy(id = "quiet", remind = -1)))
        assertEquals(listOf("a"), CalendarReminders.decode(preferences.getString("events", "")!!).map { it.id })
        CalendarReminders.update(context, emptyList())
        assertFalse("Far" in preferences.getString("events", "")!!)
    }

    private fun waitUntil(done: () -> Boolean) { val end = System.currentTimeMillis() + 5_000; while (!done() && System.currentTimeMillis() < end) Thread.sleep(50) }
}
