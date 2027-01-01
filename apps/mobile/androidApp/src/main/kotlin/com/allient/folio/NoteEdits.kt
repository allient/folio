package com.allient.folio

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.Closeable
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.Executors

/** The day of an instant where the person is, as [CalendarDays] counts. */
internal fun dayOf(millis: Long, zone: ZoneId = ZoneId.systemDefault()): Int = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().toEpochDay().toInt()

/**
 * Which pages were worked on each day and when, for the calendar: ids and times only, never a title or anything written. It stays on
 * the device and is not in backups; a note says its own first and last day ([DayWork.notes]). A database of its own, as
 * [ReadingStatistics], so the library's needs no migration. Not on the main thread.
 */
internal class NoteEdits(context: Context, name: String? = DATABASE) : Closeable {
    private val helper = object : SQLiteOpenHelper(context, name, null, 2) {
        override fun onCreate(db: SQLiteDatabase) {
            // A row is one stretch of work on a page; after a pause there is another.
            db.execSQL("CREATE TABLE stretches (day INTEGER NOT NULL, note TEXT NOT NULL, page TEXT NOT NULL, first_at INTEGER NOT NULL, last_at INTEGER NOT NULL)")
            db.execSQL("CREATE INDEX stretches_page ON stretches(day, note, page)")
        }
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion != 1) error("Unsupported edits database migration")
            onCreate(db)
            // Version 1 (never released) knew only the first and the last time of a day: with a pause between them they are two moments, not one long stretch.
            db.execSQL("INSERT INTO stretches SELECT day, note, page, CASE WHEN last_at - first_at < ${Stretch.PAUSE} THEN first_at ELSE last_at END, last_at FROM edits")
            db.execSQL("INSERT INTO stretches SELECT day, note, page, first_at, first_at FROM edits WHERE last_at - first_at >= ${Stretch.PAUSE}")
            db.execSQL("DROP TABLE edits")
        }
    }

    fun add(edits: List<NoteEdit>, zone: ZoneId = ZoneId.systemDefault()) {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            for (edit in edits) {
                val row = arrayOf<Any>(edit.from, edit.at, dayOf(edit.at, zone), edit.noteId, edit.pageId, edit.at + Stretch.PAUSE, edit.from - Stretch.PAUSE)
                val known = db.compileStatement("UPDATE stretches SET first_at = MIN(first_at, ?), last_at = MAX(last_at, ?) WHERE day = ? AND note = ? AND page = ? AND first_at < ? AND last_at > ?").use { it.bindAll(row); it.executeUpdateDelete() }
                if (known == 0) db.insertOrThrow("stretches", null, ContentValues().apply {
                    put("day", dayOf(edit.at, zone)); put("note", edit.noteId); put("page", edit.pageId); put("first_at", edit.from); put("last_at", edit.at)
                })
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    private fun android.database.sqlite.SQLiteStatement.bindAll(values: Array<Any>) = values.forEachIndexed { index, value ->
        when (value) { is Long -> bindLong(index + 1, value); is Int -> bindLong(index + 1, value.toLong()); else -> bindString(index + 1, value.toString()) }
    }

    fun all(): List<NoteEdit> = helper.readableDatabase.rawQuery("SELECT note, page, last_at, first_at FROM stretches", null).use {
        buildList { while (it.moveToNext()) add(NoteEdit(it.getString(0), it.getString(1), it.getLong(2), it.getLong(3))) }
    }

    override fun close() = helper.close()

    companion object {
        const val DATABASE = "note-edits.db"
        /** A page being written on is noted again only after this long: the calendar shows minutes. */
        private const val AGAIN = 60_000L
        private val worker = Executors.newSingleThreadExecutor { Thread(it, "note-edits").apply { isDaemon = true } }
        /** When each page was last noted, by day; main thread only. */
        private val noted = HashMap<Triple<Int, String, String>, Long>()

        /** Notes what a save is about to change. On the main thread with every stroke, so it only compares and hands over. */
        fun note(context: Context, before: List<Notebook>, after: List<Notebook>) {
            val edits = DayWork.edits(before, after) { dayOf(it) }.filter { edit ->
                val key = Triple(dayOf(edit.at), edit.noteId, edit.pageId)
                (edit.at - (noted[key] ?: 0L) >= AGAIN).also { if (it) noted[key] = edit.at }
            }
            if (edits.isEmpty()) return
            val app = context.applicationContext
            worker.execute { runCatching { NoteEdits(app).use { it.add(edits) } }.onFailure { AppAnalytics.recordFailure(it, "note_edits") } }
        }

        /** Everything noted so far, after what is still being written. */
        fun read(context: Context): List<NoteEdit> =
            worker.submit<List<NoteEdit>> { runCatching { NoteEdits(context.applicationContext).use { it.all() } }.onFailure { AppAnalytics.recordFailure(it, "note_edits") }.getOrDefault(emptyList()) }.get()
    }
}
