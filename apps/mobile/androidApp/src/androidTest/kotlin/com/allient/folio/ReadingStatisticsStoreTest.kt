package com.allient.folio

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.allient.folio.reader.ReaderDocument
import com.allient.folio.reader.ReadingTime
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReadingStatisticsStoreTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "reading-statistics-test.db"
    private var store = ReadingStatistics(context, name)
    private fun book(id: String, hash: String = "hash $id") = ReaderDocument(id, "Book $id", format = "PDF", path = "", contentHash = hash)
    private fun read(book: ReaderDocument, day: Int, at: Long, millis: Long, progress: Double = .5, end: Boolean = false) = store.add(ReadingTime(book, day, at, millis, progress, end))
    private fun sessions() = android.database.sqlite.SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, 0).use { db ->
        db.rawQuery("SELECT COUNT(*) FROM sessions", null).use { it.moveToFirst(); it.getInt(0) } }

    @After fun remove() { store.close(); context.deleteDatabase(name) }

    @Test fun timeIsKeptByDayAndByBook() {
        val one = book("1"); val two = book("2")
        read(one, 100, 1_000_000, 30_000); read(one, 100, 1_030_000, 30_000); read(two, 100, 1_100_000, 10_000)
        read(one, 101, 90_000_000, 5_000); read(one, 101, 90_000_000, 0)
        store.close(); store = ReadingStatistics(context, name)
        val summary = store.summary(today = 101, annotations = 3)
        assertEquals(mapOf(100 to 70_000L, 101 to 5_000L), summary.days)
        assertEquals(listOf("Book 1" to 65_000L, "Book 2" to 10_000L), summary.books.map { it.title to it.millis })
        assertEquals(5_000L, summary.todayMillis); assertEquals(3, summary.annotations)
        assertEquals("one sitting is one session", 3, sessions())
        val days = store.days()
        assertEquals("the last one first", listOf(Triple("hash 2", 10_000L, 1_100_000L), Triple("hash 1", 60_000L, 1_030_000L)), days.getValue(100).map { Triple(it.hash, it.millis, it.at) })
        assertEquals(listOf("hash 1"), days.getValue(101).map { it.hash })
    }

    @Test fun aBreakStartsANewSession() {
        read(book("1"), 100, 1_000_000, 30_000); read(book("1"), 100, 5_000_000, 30_000)
        assertEquals(2, sessions())
    }

    @Test fun aBookIsFinishedOnceItWasReadToItsEnd() {
        read(book("1"), 100, 1_000_000, 10_000, 1.0, end = true)
        assertEquals("only a glance", 0, store.summary(100, 0).finished.size)
        read(book("1"), 100, 1_060_000, 55_000, 1.0, end = true)
        read(book("1"), 105, 9_000_000, 55_000, 1.0, end = true)
        assertEquals("the first time counts", listOf(1_060_000L), store.summary(105, 0).finished.map { it.finishedAt })
    }

    @Test fun aBookAddedAgainKeepsItsTime() {
        read(book("1", "same"), 100, 1_000_000, 30_000); read(book("9", "same"), 101, 90_000_000, 30_000)
        assertEquals(listOf("Book 9" to 60_000L), store.summary(101, 0).books.map { it.title to it.millis })
    }
}
