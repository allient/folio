package com.allient.folio

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.allient.folio.reader.ReadBook
import com.allient.folio.reader.ReadingSummary
import com.allient.folio.reader.ReadingTime
import java.io.Closeable

/**
 * What was read, when and for how long: the data of a statistics page that is still to come. It stays on the device, never
 * goes to analytics and is not in backups. A database of its own, so the reader's live one needs no migration. A book is
 * known by its content, so it keeps its time when it is deleted and added again. Not on the main thread.
 */
internal class ReadingStatistics(context: Context, name: String? = DATABASE) : Closeable {
    private val helper = object : SQLiteOpenHelper(context, name, null, 1) {
        override fun onConfigure(db: SQLiteDatabase) { db.setForeignKeyConstraintsEnabled(true) }
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE books (hash TEXT PRIMARY KEY, title TEXT NOT NULL, author TEXT NOT NULL, format TEXT NOT NULL, progress REAL NOT NULL, " +
                "first_read INTEGER NOT NULL, last_read INTEGER NOT NULL, finished_at INTEGER NOT NULL DEFAULT 0)")
            db.execSQL("CREATE TABLE sessions (id INTEGER PRIMARY KEY, book TEXT NOT NULL REFERENCES books(hash) ON DELETE CASCADE, day INTEGER NOT NULL, " +
                "started_at INTEGER NOT NULL, ended_at INTEGER NOT NULL, millis INTEGER NOT NULL, from_progress REAL NOT NULL, to_progress REAL NOT NULL)")
            db.execSQL("CREATE INDEX sessions_day ON sessions(day)")
            db.execSQL("CREATE INDEX sessions_book ON sessions(book, ended_at)")
        }
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) { error("Unsupported statistics database migration") }
    }

    /** Adds [time] to the session of its book, or starts a new one after a break or on another day. */
    fun add(time: ReadingTime) {
        if (time.millis <= 0) return
        val hash = time.book.contentHash
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            val book = ContentValues().apply {
                put("title", time.book.title); put("author", time.book.author); put("format", time.book.format)
                put("progress", time.progress); put("last_read", time.at)
            }
            if (db.update("books", book, "hash = ?", arrayOf(hash)) == 0)
                db.insertOrThrow("books", null, book.apply { put("hash", hash); put("first_read", time.at - time.millis) })
            val open = db.rawQuery("SELECT id, day, ended_at FROM sessions WHERE book = ? ORDER BY ended_at DESC LIMIT 1", arrayOf(hash)).use {
                if (it.moveToFirst() && it.getInt(1) == time.day && time.at - time.millis - it.getLong(2) in -SAME_SESSION..SAME_SESSION) it.getLong(0) else null
            }
            if (open != null) db.execSQL("UPDATE sessions SET ended_at = ?, millis = millis + ?, to_progress = ? WHERE id = ?", arrayOf<Any>(time.at, time.millis, time.progress, open))
            else db.insertOrThrow("sessions", null, ContentValues().apply {
                put("book", hash); put("day", time.day); put("started_at", time.at - time.millis); put("ended_at", time.at); put("millis", time.millis)
                put("from_progress", time.progress); put("to_progress", time.progress)
            })
            // A glance at the last page of a book is not the end of reading it.
            if (time.atEnd) db.execSQL("UPDATE books SET finished_at = ? WHERE hash = ? AND finished_at = 0 AND (SELECT SUM(millis) FROM sessions WHERE book = ?) >= ?",
                arrayOf<Any>(time.at, hash, hash, FINISHED_AFTER))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    /** The books read each day, by content hash, the last one first: how long, until when and the times it was. */
    fun days(): Map<Int, List<BookTime>> = helper.readableDatabase.rawQuery("SELECT day, book, millis, started_at, ended_at FROM sessions", null).use {
        val days = HashMap<Int, HashMap<String, BookTime>>()
        while (it.moveToNext()) {
            val books = days.getOrPut(it.getInt(0)) { HashMap() }; val hash = it.getString(1); val time = Stretch(it.getLong(3), it.getLong(4)); val before = books[hash]
            books[hash] = BookTime(hash, it.getLong(2) + (before?.millis ?: 0), maxOf(time.to, before?.at ?: 0), before?.times.orEmpty() + time)
        }
        days.mapValues { (_, books) -> books.values.sortedByDescending { book -> book.at } }
    }

    class BookTime(val hash: String, val millis: Long, val at: Long, val times: List<Stretch>)

    /** [annotations] are counted by the reader's own store ([ReaderStore.markCount]). */
    fun summary(today: Int, annotations: Int): ReadingSummary {
        val db = helper.readableDatabase
        val days = db.rawQuery("SELECT day, SUM(millis) FROM sessions GROUP BY day ORDER BY day", null).use { buildMap { while (it.moveToNext()) put(it.getInt(0), it.getLong(1)) } }
        val books = db.rawQuery("SELECT hash, title, author, format, (SELECT COALESCE(SUM(millis), 0) FROM sessions WHERE book = hash), progress, first_read, last_read, finished_at " +
            "FROM books ORDER BY last_read DESC", null).use { row ->
            buildList { while (row.moveToNext()) add(ReadBook(row.getString(0), row.getString(1), row.getString(2), row.getString(3), row.getLong(4), row.getDouble(5), row.getLong(6), row.getLong(7), row.getLong(8))) }
        }
        return ReadingSummary(today, days, books, annotations)
    }

    override fun close() = helper.close()

    companion object {
        const val DATABASE = "reading-statistics.db"
        private const val SAME_SESSION = 10 * 60_000L
        private const val FINISHED_AFTER = 60_000L
    }
}
