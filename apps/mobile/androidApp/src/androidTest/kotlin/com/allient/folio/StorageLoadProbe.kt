package com.allient.folio

import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import kotlin.random.Random

/** Not pass/fail: where loading a big canvas spends its time (look for "LOAD" in the log). */
class StorageLoadProbe {
    @org.junit.Ignore("A measuring tool: remove this line to run it and read LOAD in the log")
    @Test fun probe() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val storage = NotebookStorage(context)
        val random = Random(9)
        val strokes = List(10000) {
            var x = (random.nextFloat() - .5f) * 6f; var y = (random.nextFloat() - .5f) * 6f
            InkStroke("Pen", android.graphics.Color.BLACK, 2f, List(60) { x += (random.nextFloat() - .5f) * .02f; y += (random.nextFloat() - .5f) * .02f; InkPoint(x, y, .5f, it * 8L) }, engine = JetpackInkEngine.FORMAT)
        }
        val book = Notebook(id = "load-probe", title = "Load probe", infiniteCanvas = true, pages = listOf(NotebookPage(strokes = strokes)))
        storage.save(storage.load().filterNot { it.title == "Load probe" } + book)
        // Reading the page text alone, with different chunk sizes and cursor windows.
        val db = android.database.sqlite.SQLiteDatabase.openDatabase(context.getDatabasePath("knotes.db").path, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY)
        val (pageId, length) = db.rawQuery("SELECT id, length(payload) FROM pages ORDER BY length(payload) DESC LIMIT 1", null).use { it.moveToFirst(); it.getString(0) to it.getLong(1) }
        fun readAll(chunk: Long, windowBytes: Long?): Long {
            val start = SystemClock.uptimeMillis(); var offset = 1L; var total = 0L
            while (offset <= length) {
                val factory = android.database.sqlite.SQLiteDatabase.CursorFactory { _, driver, editTable, query ->
                    android.database.sqlite.SQLiteCursor(driver, editTable, query).also { if (windowBytes != null) it.window = android.database.CursorWindow("probe", windowBytes) }
                }
                db.rawQueryWithFactory(factory, "SELECT substr(payload, $offset, $chunk) FROM pages WHERE id = ?", arrayOf(pageId), "pages").use { it.moveToFirst(); total += it.getString(0).length }
                offset += chunk
            }
            check(total == length)
            return SystemClock.uptimeMillis() - start
        }
        println("LOAD page of $length characters: 256K chunks ${readAll(262_144, null)} ms; 1M ${readAll(1_000_000, 8L shl 20)} ms; 2M ${readAll(2_000_000, 12L shl 20)} ms; 4M ${readAll(4_000_000, 20L shl 20)} ms")
        db.close()
        val samples = java.util.concurrent.CopyOnWriteArrayList<String>()
        val loader = Thread.currentThread()
        val watcher = Thread { while (!Thread.interrupted()) {
            samples += loader.stackTrace.take(6).joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
            try { Thread.sleep(100) } catch (_: InterruptedException) { break }
        } }.apply { start() }
        val start = SystemClock.uptimeMillis()
        storage.load()
        val took = SystemClock.uptimeMillis() - start
        watcher.interrupt()
        println("LOAD took $took ms; top: " + samples.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(5).joinToString(" || ") { "${it.value}x ${it.key}" })
        storage.save(storage.load().filterNot { it.title == "Load probe" })
    }
}
