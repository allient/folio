package com.allient.folio

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit

/**
 * The reminders of the calendar. The library writes the events that remind ([update]); what rings reads only those, never
 * the library. Only the next reminder is waited for, and it is worked out again after every change, a restart and a new
 * time or time zone, because an event is at nine wherever the person is.
 *
 * Folio asks for no exact alarms, so Android may ring up to ten minutes late. Some tablets drop alarms altogether: a
 * WorkManager job waits for the same minute, and whichever comes first rings ([ring] never says a thing twice).
 */
internal object CalendarReminders {
    private const val CHANNEL = "calendar"
    private const val NOTIFICATION = 42
    private const val WORK = "folio-calendar"
    /** Reminders that passed while the device was off are still said for this long. */
    private const val LATE = 24 * 60L
    private const val WINDOW = 10 * 60_000L

    private fun preferences(context: Context) = context.applicationContext.getSharedPreferences("calendar", Context.MODE_PRIVATE)

    /** Minutes since 1970-01-01 on the clock of the wall, the count of [CalendarEvent.nextReminder]. */
    internal fun wallMinute(now: LocalDateTime = LocalDateTime.now()): Long = Math.floorDiv(now.toEpochSecond(ZoneOffset.UTC), 60L)

    /**
     * The instant of a minute of the wall clock. One that a clock change skips is the first one after it; one that comes twice
     * is the second time when the first is before [now].
     */
    internal fun instant(minute: Long, zone: ZoneId = ZoneId.systemDefault(), now: Long = 0): Long {
        val at = LocalDateTime.ofEpochSecond(minute * 60, 0, ZoneOffset.UTC).atZone(zone)
        return at.toInstant().toEpochMilli().takeIf { it >= now } ?: at.withLaterOffsetAtOverlap().toInstant().toEpochMilli()
    }

    /** Keeps the events that remind and waits for the next one. What an earlier version of them still had to say is said first. */
    @Synchronized
    fun update(context: Context, events: List<CalendarEvent>) {
        val text = encode(events.filter { it.remind >= 0 && !it.done })
        val preferences = preferences(context)
        // Nothing new, but Android forgets the alarms of an app that was stopped by force: wait again.
        if (text == preferences.getString("events", "[]")) return ring(context)
        // What was just ticked off has nothing more to say.
        ring(context, done = events.filter { it.done }.mapTo(HashSet()) { it.id })
        // From now on: an event added this evening does not remind of this morning.
        val heard = heard(preferences); val ids = events.mapTo(HashSet()) { it.id }
        heard.keys().asSequence().toList().forEach { if (it !in ids) heard.remove(it) }
        preferences.edit().putString("events", text).putString("heard", heard.toString()).putLong("said", wallMinute()).apply()
        wait(context)
    }

    /** Says every reminder whose minute came since the last time, then waits for the next. */
    @Synchronized
    fun ring(context: Context, now: Long = wallMinute(), done: Set<String> = emptySet()) {
        val preferences = preferences(context)
        val events = decode(preferences.getString("events", "[]").orEmpty()).filter { it.id !in done }
        val said = preferences.getLong("said", now)
        // A clock set back (a flight to the west) begins again from there, so what was said is known by its event and minute.
        if (said < now) {
            val heard = heard(preferences)
            for ((event, day) in due(events, maxOf(said, now - LATE), now)) {
                val minute = event.reminderMinute(day)
                if (heard.optLong(event.id, -1) != minute) { show(context, event, day); heard.put(event.id, minute) }
            }
            preferences.edit().putString("heard", heard.toString()).apply()
        }
        preferences.edit().putLong("said", now).apply()
        wait(context)
    }

    /** The minute each event last reminded of. */
    private fun heard(preferences: android.content.SharedPreferences) = runCatching { JSONObject(preferences.getString("heard", "{}").orEmpty()) }.getOrDefault(JSONObject())

    /** The events that remind after [after] and up to [until], each once with the last day it reminds of. */
    internal fun due(events: List<CalendarEvent>, after: Long, until: Long): List<Pair<CalendarEvent, Int>> = events.mapNotNull { event ->
        var from = after; var day = -1
        while (true) { val (minute, on) = event.nextReminder(from) ?: break; if (minute > until) break; from = minute; day = on }
        if (day < 0) null else event to day
    }

    private fun wait(context: Context) {
        val preferences = preferences(context)
        val said = preferences.getLong("said", wallMinute())
        val next = decode(preferences.getString("events", "[]").orEmpty()).mapNotNull { it.nextReminder(said)?.first }.minOrNull()
        val alarms = context.getSystemService(AlarmManager::class.java)
        val exactish = pending(context, 1); val idle = pending(context, 2)
        if (next == null) {
            alarms?.cancel(exactish); alarms?.cancel(idle)
            WorkManager.getInstance(context).cancelUniqueWork(WORK)
            return
        }
        val at = instant(next, now = System.currentTimeMillis()).coerceAtLeast(System.currentTimeMillis())
        // The first is the punctual one; the second still rings while the device sleeps deeply.
        runCatching { alarms?.setWindow(AlarmManager.RTC_WAKEUP, at, WINDOW, exactish); alarms?.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, idle) }
            .onFailure { AppAnalytics.recordError(it, "calendar_alarm") }
        WorkManager.getInstance(context).enqueueUniqueWork(WORK, if (working) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<Worker>().setInitialDelay((at - System.currentTimeMillis()).coerceAtLeast(0) + 1_000, TimeUnit.MILLISECONDS).build())
    }

    private fun pending(context: Context, code: Int) = PendingIntent.getBroadcast(context, code, Intent(context, CalendarReceiver::class.java).setAction("com.allient.folio.CALENDAR"),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    @android.annotation.SuppressLint("MissingPermission")
    private fun show(context: Context, event: CalendarEvent, day: Int) {
        if (!StudyReminder.allowed(context)) return
        val resources = AppLocales.resources(context)
        val manager = NotificationManagerCompat.from(context)
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(CHANNEL, resources.getString(R.string.calendar_name), NotificationManager.IMPORTANCE_HIGH))
        val words = calendarWords(context, resources.configuration.locales[0])
        // With the app lock on, a notification does not say what the event is.
        val title = if (AppLock.enabled(context)) resources.getString(R.string.calendar_name) else event.title
        manager.notify(event.id, NOTIFICATION, NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFF2F7A68.toInt())
            .setContentTitle(title)
            .setContentText(if (event.allDay) words.fullDay(day) else words.fullDay(day) + ", " + words.time(event.minute))
            .setContentIntent(AppShortcut.pending(context, AppShortcut.CALENDAR + day))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build())
    }

    internal fun encode(events: List<CalendarEvent>): String = JSONArray().apply {
        events.sortedBy { it.id }.forEach { put(JSONObject().put("id", it.id).put("day", it.day).put("title", it.title).put("minute", it.minute).put("remind", it.remind).put("repeat", it.repeat)) }
    }.toString()

    internal fun decode(text: String): List<CalendarEvent> = runCatching {
        val all = JSONArray(text)
        List(all.length()) { all.getJSONObject(it).run { CalendarEvent(getString("id"), getInt("day"), getString("title"), getInt("minute"), getInt("remind"), getString("repeat")) } }
    }.getOrDefault(emptyList())

    /** True while [Worker] runs: replacing the work would then cancel the one that asks. */
    @Volatile private var working = false

    class Worker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
        override suspend fun doWork(): Result {
            synchronized(CalendarReminders) { working = true; try { ring(applicationContext) } finally { working = false } }
            return Result.success()
        }
    }
}

/** An alarm of the calendar, or a restart, a new time or a new time zone, after which the next one is worked out again. */
class CalendarReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = CalendarReminders.ring(context.applicationContext)
}
