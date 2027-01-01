package com.allient.folio

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.view.View
import android.widget.RemoteViews
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.allient.folio.home.ReminderHost
import com.allient.folio.reader.ReaderDocument
import java.time.LocalTime
import java.util.concurrent.TimeUnit

/**
 * What the reminder and the widget know of the library ([StudySummary]), and when the reminder rings, in the `study`
 * preferences. The library writes the summary when it changes; the reminder and the widget only read it.
 */
internal class StudySummaryStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("study", Context.MODE_PRIVATE)

    fun read(): StudySummary = StudySummary.decode(preferences.getString("summary", "").orEmpty())

    /** Saves [summary]; false when it says nothing new. */
    fun write(summary: StudySummary): Boolean {
        val text = summary.encode()
        if (text == preferences.getString("summary", null)) return false
        preferences.edit().putString("summary", text).apply()
        return true
    }

    /** Minutes since midnight, or null while the reminder is off. */
    var reminder: Int?
        get() = preferences.getInt("reminder", -1).takeIf { it in 0 until 24 * 60 }
        set(value) { preferences.edit().apply { if (value == null) remove("reminder") else putInt("reminder", value) }.apply() }
}

/** The summary of what is in the library now, without the cards of [leftOut]. */
internal fun studySummary(notebooks: List<Notebook>, books: List<ReaderDocument>, leftOut: Set<String> = emptySet()): StudySummary {
    val live = notebooks.filter { it.deletedAt == 0L }
    val note = live.filter { it.openedAt > 0 }.maxByOrNull { it.openedAt }
    val book = books.filter { it.deletedAt == 0L && it.openedAt > 0 }.maxByOrNull { it.openedAt }
    val last = when {
        note != null && note.openedAt >= (book?.openedAt ?: 0L) -> LastOpened("note", note.id, note.title)
        book != null -> LastOpened("book", book.id, book.title)
        else -> null
    }
    return StudySummary.of(live.asSequence().filter { it.id !in leftOut }.flatMap { it.pages }.flatMap { it.blocks }.filter { it.kind == InkBlock.Cover }.map { it.review }, last)
}

/** What a tap outside the app asks for: the reminder and the widget start [MainActivity] with one of these. */
internal object AppShortcut {
    const val EXTRA = "folio.open"
    const val REVIEW = "review"
    const val NEW_NOTE = "new-note"
    /** Opens what was open last, looked up again when it is tapped. */
    const val LAST = "last"
    /** Followed by a day: opens the calendar there. */
    const val CALENDAR = "calendar:"

    fun intent(context: Context, what: String?): Intent = Intent(context, MainActivity::class.java)
        .setAction("com.allient.folio.OPEN." + (what ?: "home"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        .apply { if (what != null) putExtra(EXTRA, what) }

    fun pending(context: Context, what: String?): PendingIntent =
        PendingIntent.getActivity(context, what.hashCode(), intent(context, what), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
}

/** Once a day, if cards are due, one notification. WorkManager keeps the time, so no alarm permission is needed. */
internal object StudyReminder {
    private const val WORK = "folio-study-reminder"
    private const val CHANNEL = "study-reminder"
    private const val NOTIFICATION = 41

    fun allowed(context: Context): Boolean = NotificationManagerCompat.from(context).areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    fun set(context: Context, at: Int?) {
        StudySummaryStore(context).reminder = at
        if (at == null) { WorkManager.getInstance(context).cancelUniqueWork(WORK); NotificationManagerCompat.from(context).cancel(NOTIFICATION) }
        else schedule(context, at, ExistingWorkPolicy.REPLACE)
    }

    private fun schedule(context: Context, at: Int, policy: ExistingWorkPolicy) {
        val now = LocalTime.now()
        val wait = DailyTime.minutesUntil(at, now.hour * 60 + now.minute)
        WorkManager.getInstance(context).enqueueUniqueWork(WORK, policy, OneTimeWorkRequestBuilder<Worker>().setInitialDelay(wait * 60L - now.second, TimeUnit.SECONDS).build())
    }

    /** Shows the notification for [due] cards. Nothing is shown when nothing is due, or while Folio may not notify. */
    @android.annotation.SuppressLint("MissingPermission")
    fun show(context: Context, due: Int) {
        if (due <= 0 || !allowed(context)) return
        val resources = AppLocales.resources(context)
        val manager = NotificationManagerCompat.from(context)
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(CHANNEL, resources.getString(R.string.reminder_channel), NotificationManager.IMPORTANCE_DEFAULT))
        manager.notify(NOTIFICATION, NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFF2F7A68.toInt())
            .setContentTitle(resources.getQuantityString(R.plurals.cards_to_review, due, due))
            .setContentText(resources.getString(R.string.reminder_text))
            .setContentIntent(AppShortcut.pending(context, AppShortcut.REVIEW))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .build())
    }

    class Worker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
        override suspend fun doWork(): Result {
            val store = StudySummaryStore(applicationContext)
            val at = store.reminder ?: return Result.success()
            show(applicationContext, store.read().due(studyToday()))
            StudyWidget.refresh(applicationContext)
            // Tomorrow's is appended: replacing would cancel the work that is running this.
            schedule(applicationContext, at, ExistingWorkPolicy.APPEND_OR_REPLACE)
            return Result.success()
        }
    }
}

/** The reminder's row on the Study screen. Turning it on asks for the notification permission first (Android 13 and later). */
@Composable
internal fun rememberReminderHost(): ReminderHost {
    val context = LocalContext.current
    val store = remember(context) { StudySummaryStore(context) }
    var at by remember { mutableStateOf(store.reminder) }
    var allowed by remember { mutableStateOf(StudyReminder.allowed(context)) }
    // Coming back from the settings with notifications allowed clears the warning.
    LifecycleResumeEffect(Unit) { allowed = StudyReminder.allowed(context); onPauseOrDispose {} }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = StudyReminder.allowed(context) }
    val format = android.text.format.DateFormat.getTimeFormat(context)
    return ReminderHost(at, blocked = at != null && !allowed, clock24 = android.text.format.DateFormat.is24HourFormat(context),
        format = { minutes -> format.format(java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, minutes / 60); set(java.util.Calendar.MINUTE, minutes % 60) }.time) },
        onChange = { time ->
            if (time != null && at == null) AppAnalytics.event("reminder_on")
            at = time; StudyReminder.set(context, time)
            if (time != null && !allowed && Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        },
        onOpenSettings = {
            openNotificationSettings(context)
        })
}

/** Folio's page in Android's settings where its notifications are allowed. */
internal fun openNotificationSettings(context: Context) {
    val intent = if (Build.VERSION.SDK_INT >= 26) Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
        else Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", context.packageName, null))
    runCatching { context.startActivity(intent) }
}

/** The home screen widget: cards to review, what was open last, and a new note. It reads the summary, never the library. */
class StudyWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = ids.forEach { manager.updateAppWidget(it, views(context)) }

    companion object {
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = runCatching { manager.getAppWidgetIds(ComponentName(context, StudyWidget::class.java)) }.getOrNull() ?: return
            if (ids.isNotEmpty()) manager.updateAppWidget(ids, views(context))
        }

        internal fun views(context: Context): RemoteViews {
            val resources = AppLocales.resources(context)
            val summary = StudySummaryStore(context).read()
            val due = summary.due(studyToday())
            return RemoteViews(context.packageName, R.layout.widget_study).apply {
                setTextViewText(R.id.widget_cards, if (due == 0) resources.getString(R.string.widget_nothing_due) else resources.getQuantityString(R.plurals.cards_to_review, due, due))
                setViewVisibility(R.id.widget_mark, if (due == 0) View.GONE else View.VISIBLE)
                setOnClickPendingIntent(R.id.widget_cards_row, AppShortcut.pending(context, if (due == 0) null else AppShortcut.REVIEW))
                // With the app lock on, no title of a note or book stands on the home screen.
                val last = summary.last?.title?.takeIf { it.isNotBlank() && !AppLock.enabled(context) }
                setTextViewText(R.id.widget_last, if (last == null) resources.getString(R.string.widget_open_folio) else resources.getString(R.string.widget_continue, last))
                setOnClickPendingIntent(R.id.widget_last, AppShortcut.pending(context, if (last == null) null else AppShortcut.LAST))
                setContentDescription(R.id.widget_new, resources.getString(R.string.widget_new_note))
                setOnClickPendingIntent(R.id.widget_new, AppShortcut.pending(context, AppShortcut.NEW_NOTE))
            }
        }
    }
}
