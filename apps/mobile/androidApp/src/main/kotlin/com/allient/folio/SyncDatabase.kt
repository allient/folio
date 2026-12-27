package com.allient.folio

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File

/**
 * What this device remembers about the synced folder ([SyncMemory]), and digests it need not work out again. It holds no
 * notes and is in no backup nor in a move to another device (`noBackupFilesDir`); where private files are copied all the
 * same, [install] tells, and the copy starts afresh: two devices must not write under one name. A device that loses it takes a new name ([device]) and compares everything once more.
 */
internal class SyncDatabase(context: Context, private val install: (File) -> String = { installOf(context, it) }) :
    SQLiteOpenHelper(context, file(context).path, null, 1), SyncMemory {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE state(key TEXT PRIMARY KEY, value TEXT NOT NULL)")
        db.execSQL("CREATE TABLE records(id TEXT PRIMARY KEY, record TEXT NOT NULL)")
        db.execSQL("CREATE TABLE headers(name TEXT PRIMARY KEY, size INTEGER NOT NULL, modified INTEGER NOT NULL, header TEXT NOT NULL, whole INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE digests(id TEXT PRIMARY KEY, stamp INTEGER NOT NULL, body TEXT NOT NULL)")
        db.execSQL("CREATE TABLE media(path TEXT PRIMARY KEY, size INTEGER NOT NULL, modified INTEGER NOT NULL, hash TEXT NOT NULL)")
        db.execSQL("CREATE INDEX media_hash ON media(hash)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    override fun onOpen(db: SQLiteDatabase) {
        if (db.isReadOnly) return
        val now = install(File(db.path))
        val before = db.rawQuery("SELECT value FROM state WHERE key = 'install'", null).use { if (it.moveToFirst()) it.getString(0) else null }
        if (before == now) return
        db.beginTransaction()
        try {
            if (before != null) forget(db)
            db.replaceOrThrow("state", null, ContentValues().apply { put("key", "install"); put("value", now) })
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    private fun forget(db: SQLiteDatabase) { db.delete("records", null, null); db.delete("headers", null, null); db.delete("state", "key != 'install'", null) }

    /** For another folder: what is known about the old one says nothing about it. */
    fun forgetFolder() = writableDatabase.run {
        beginTransaction()
        try { forget(this); setTransactionSuccessful() } finally { endTransaction() }
    }

    private fun text(sql: String, vararg args: String) = readableDatabase.rawQuery(sql, args).use { if (it.moveToFirst()) it.getString(0) else null }
    private fun put(table: String, vararg values: Pair<String, Any>) {
        writableDatabase.replaceOrThrow(table, null, ContentValues().apply { values.forEach { (key, value) -> if (value is Long) put(key, value) else put(key, value as String) } })
    }

    override val device: String get() = text("SELECT value FROM state WHERE key = 'device'") ?: newDevice()
    override fun renew() { newDevice() }
    private fun newDevice() = newId().also { put("state", "key" to "device", "value" to it) }
    override fun nextCount(): Long = SyncClock.after(text("SELECT value FROM state WHERE key = 'count'")?.toLong() ?: 0).also { put("state", "key" to "count", "value" to it.toString()) }
    override fun record(id: String) = text("SELECT record FROM records WHERE id = ?", id)?.let(SyncJson::readRecord)
    override fun put(id: String, record: SyncRecord) = put("records", "id" to id, "record" to SyncJson.record(record))

    fun header(file: SyncFile): SyncHeader? = text("SELECT header FROM headers WHERE name = ? AND size = ? AND modified = ?", file.name, file.size.toString(), file.modified.toString())
        ?.let { SyncJson.readHeader(notebookReader.metadata(it)) }
    /** [whole]: all of the file was read or written here, not only its header. */
    fun putHeader(file: SyncFile, header: SyncHeader, whole: Boolean) =
        put("headers", "name" to file.name, "size" to file.size, "modified" to file.modified, "header" to SyncJson.header(header), "whole" to if (whole) 1L else 0L)
    fun isWhole(file: SyncFile) = text("SELECT name FROM headers WHERE name = ? AND size = ? AND modified = ? AND whole = 1", file.name, file.size.toString(), file.modified.toString()) != null

    fun digest(id: String, stamp: Long): String? = text("SELECT body FROM digests WHERE id = ? AND stamp = ?", id, stamp.toString())
    fun putDigest(id: String, stamp: Long, body: String) = put("digests", "id" to id, "stamp" to stamp, "body" to body)

    fun mediaHash(file: File): String? = text("SELECT hash FROM media WHERE path = ? AND size = ? AND modified = ?", file.path, file.length().toString(), file.lastModified().toString())
    fun putMedia(file: File, hash: String) = put("media", "path" to file.path, "size" to file.length(), "modified" to file.lastModified(), "hash" to hash)
    /** A file here whose content has [hash]. */
    fun media(hash: String): File? = text("SELECT path FROM media WHERE hash = ?", hash)?.let(::File)?.takeIf { it.isFile && mediaHash(it) == hash }

    companion object {
        fun file(context: Context) = File(context.noBackupFilesDir, "folder-sync.db")

        /** Changes when the app is installed again and when its files are copied: a copy of [database] is another file. Never leaves the device. */
        private fun installOf(context: Context, database: File): String {
            val installed = context.packageManager.getPackageInfo(context.packageName, 0).firstInstallTime
            return "$installed/${android.system.Os.stat(database.path).st_ino}"
        }
    }
}
