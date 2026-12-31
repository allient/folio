package com.allient.folio

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.provider.CalendarContract
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The calendars that are not Folio's: those Android keeps on the device (with its permission) and those of CalDAV accounts.
 * They are only read. Accounts and what was last read stay in the app's private files, out of every backup, the password
 * encrypted with a key of the device's key store. Asked for while the calendar is open, never in the background. Nothing
 * of it is ever logged or reported: a server's address already says who somebody works for.
 */
internal class OutsideCalendars private constructor(private val context: Context) {
    private class Account(val id: String, val address: String, val user: String, val secret: String, val calendars: List<Kept>, val updated: Long)
    private class Kept(val id: String, val url: String, val name: String, val colour: Int, val version: String)
    private class Stored(val device: Boolean, val hidden: Set<String>, val accounts: List<Account>)

    var device by mutableStateOf(false); private set
    var deviceCalendars by mutableStateOf<List<OutsideCalendar>>(emptyList()); private set
    var accounts by mutableStateOf<List<CalendarAccount>>(emptyList()); private set
    var events by mutableStateOf<List<OutsideEvent>>(emptyList()); private set
    var reading by mutableStateOf(false); private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val lock = Mutex()
    private val folder = File(context.noBackupFilesDir, "calendars")
    private var stored: Stored? = null
    private val problems = HashMap<String, CalendarProblem>()

    fun allowed() = context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /** Shows what is known and asks the servers again when that is old, or [now]. The person can change things meanwhile. */
    fun refresh(now: Boolean = false) { scope.launch {
        change { show() }
        if (reading) return@launch
        val old = System.currentTimeMillis() - FRESH
        val due = state().accounts.filter { now || (problems[it.id] != CalendarProblem.Password && (it.updated < old || problems[it.id] == CalendarProblem.Offline)) }
        if (due.isEmpty()) return@launch
        reading = true
        try { for (account in due) read(account) } finally { reading = false }
    } }

    fun showDevice(on: Boolean) = work { keep(state().let { Stored(on, it.hidden, it.accounts) }) }
    fun showCalendar(id: String, on: Boolean) = work { keep(state().let { Stored(it.device, if (on) it.hidden - id else it.hidden + id, it.accounts) }) }
    fun remove(id: String) = work {
        withContext(Dispatchers.IO) { eventsFile(id).delete() }
        problems -= id
        keep(state().let { all -> Stored(all.device, all.hidden.filterNot { it.startsWith("$id/") }.toSet(), all.accounts.filter { it.id != id }) })
    }

    /** Connects an account and reads it. [done] gets why it could not be connected, or null; the account itself says if a calendar could not be read. */
    fun add(address: String, user: String, password: String, done: (CalendarProblem?) -> Unit) { scope.launch {
        val problem = try {
            val secret = withContext(Dispatchers.IO) { server(address, user, password).calendars().ifEmpty { throw CalDavException(CalendarProblem.NotFound) }; Secret.close(password) }
            lateinit var account: Account
            lock.withLock {
                val all = state()
                // The same account again gets its new password and keeps the rest.
                val same = all.accounts.firstOrNull { it.address == address && it.user.equals(user, true) }
                account = Account(same?.id ?: UUID.randomUUID().toString(), address, user, secret, same?.calendars.orEmpty(), 0)
                keep(Stored(all.device, all.hidden, if (same == null) all.accounts + account else all.accounts.map { if (it.id == same.id) account else it }))
            }
            read(account)
            null
        } catch (error: CancellationException) { throw error } catch (error: CalDavException) { error.problem } catch (error: Exception) { AppAnalytics.recordFailure(error, "calendars"); CalendarProblem.Other }
        done(problem)
    } }

    /** Only a debug build may go without https, and only to the developer's own computer. */
    private fun server(address: String, user: String, password: String) =
        CalDav(address, user, password, allowHttp = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0 && address.startsWith("http://localhost:"))

    private fun work(task: suspend () -> Unit) { scope.launch { change(task) } }
    /** One change at a time. The network is never waited for in here. */
    private suspend fun change(task: suspend () -> Unit) = lock.withLock { try { task() } catch (error: CancellationException) { throw error } catch (error: Exception) { AppAnalytics.recordFailure(error, "calendars") } }

    private class Read(val stretch: String, val calendars: List<Kept>, val events: List<OutsideEvent>, val problem: CalendarProblem?)

    /** Reads the calendars of [account] that changed since the last time, and puts them in place if it is still there. */
    private suspend fun read(account: Account) {
        val read = try { withContext(Dispatchers.IO) { fetch(account) } } catch (error: CancellationException) { throw error } catch (error: Throwable) { change { problems[account.id] = problemOf(error); show() }; return }
        change {
            val all = state()
            if (all.accounts.none { it.id == account.id }) return@change
            withContext(Dispatchers.IO) { saveEvents(account.id, read.stretch, read.events) }
            if (read.problem == null) problems -= account.id else problems[account.id] = read.problem
            keep(Stored(all.device, all.hidden, all.accounts.map { if (it.id == account.id) Account(it.id, it.address, it.user, it.secret, read.calendars, System.currentTimeMillis()) else it }))
        }
    }

    /** What a server sends can be too much to hold or nested too deep: that calendar is left as it was, and Folio goes on. */
    private fun problemOf(error: Throwable): CalendarProblem = when (error) {
        is CalDavException -> error.problem
        is OutOfMemoryError, is StackOverflowError -> CalendarProblem.Other
        is Exception -> { AppAnalytics.recordFailure(error, "calendars"); CalendarProblem.Other }
        else -> throw error
    }

    private fun fetch(account: Account): Read {
        val zone = ZoneId.systemDefault(); val (from, to) = stretch(zone)
        val dav = server(account.address, account.user, Secret.open(account.secret) ?: throw CalDavException(CalendarProblem.Password))
        val before = account.calendars.associateBy { it.url }; val (stretch, known) = loadEvents(account.id)
        // What was read for another stretch of days, or in another time zone, has to be read again.
        val same = stretch == "$from $zone"
        val events = ArrayList<OutsideEvent>(); var problem: CalendarProblem? = null; var silent = 0
        val calendars = dav.calendars().take(MOST_CALENDARS).map { found ->
            val id = before[found.url]?.id ?: "${account.id}/${UUID.randomUUID()}"
            var version = found.version
            events += if (same && version.isNotEmpty() && before[found.url]?.version == version) known.filter { it.calendar == id } else try {
                // One that does not answer may be slow; after two the connection is gone, and the rest need not wait for it.
                if (silent >= 2) throw CalDavException(CalendarProblem.Offline)
                val read = ArrayList<OutsideEvent>()
                for (file in dav.events(found.url, from, to)) { read += ICalendar.events(file, id, from, to, zone, MOST_EVENTS - read.size); if (read.size >= MOST_EVENTS) break }
                read
            } catch (error: Throwable) {
                if (error is CalDavException && error.problem == CalendarProblem.Offline) silent++
                // One calendar that cannot be read does not take the others with it, and keeps what was last read of it.
                problem = problemOf(error); version = ""
                if (problem == CalendarProblem.Password) throw error
                known.filter { it.calendar == id }
            }
            Kept(id, found.url, found.name, found.colour ?: COLOUR, version)
        }
        return Read("$from $zone", calendars, events, problem)
    }

    private suspend fun state(): Stored = stored ?: withContext(Dispatchers.IO) { load() }.also { stored = it }
    private suspend fun keep(next: Stored) { withContext(Dispatchers.IO) { save(next) }; stored = next; show() }

    private suspend fun show() {
        val all = state(); val zone = ZoneId.systemDefault(); val (from, to) = stretch(zone)
        val (android, mine, outside) = withContext(Dispatchers.IO) {
            val android = if (all.device && allowed()) runCatching { deviceCalendars() }.getOrDefault(emptyList()) else emptyList()
            val mine = if (android.isEmpty()) emptyList() else runCatching { deviceEvents(from, to, android.mapTo(HashSet()) { it.id }) }.getOrDefault(emptyList())
            Triple(android, mine, all.accounts.flatMap { loadEvents(it.id).second })
        }
        device = all.device
        deviceCalendars = android.map { it.copy(shown = it.id !in all.hidden) }
        accounts = all.accounts.map { account -> CalendarAccount(account.id, account.user, account.calendars.map { OutsideCalendar(it.id, it.name, it.colour, it.id !in all.hidden) }, account.updated, problems[account.id]) }
        events = (mine + outside).filter { it.calendar !in all.hidden }
    }

    // Android's own calendars.

    private fun deviceCalendars(): List<OutsideCalendar> = context.contentResolver.query(CalendarContract.Calendars.CONTENT_URI,
        arrayOf(CalendarContract.Calendars._ID, CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, CalendarContract.Calendars.CALENDAR_COLOR), "${CalendarContract.Calendars.VISIBLE} = 1", null, CalendarContract.Calendars.ACCOUNT_NAME)?.use {
        buildList { while (it.moveToNext()) add(OutsideCalendar("device/${it.getLong(0)}", it.getString(1).orEmpty(), it.getInt(2))) }
    }.orEmpty()

    private fun deviceEvents(from: Instant, to: Instant, calendars: Set<String>): List<OutsideEvent> {
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also { ContentUris.appendId(it, from.toEpochMilli()); ContentUris.appendId(it, to.toEpochMilli()) }.build()
        val columns = arrayOf(CalendarContract.Instances.CALENDAR_ID, CalendarContract.Instances.TITLE, CalendarContract.Instances.EVENT_LOCATION, CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END, CalendarContract.Instances.STATUS, CalendarContract.Instances.SELF_ATTENDEE_STATUS)
        return context.contentResolver.query(uri, columns, null, null, null)?.use {
            buildList {
                while (it.moveToNext() && size < MOST_EVENTS) {
                    val calendar = "device/${it.getLong(0)}"
                    if (calendar !in calendars || it.getInt(6) == CalendarContract.Instances.STATUS_CANCELED || it.getInt(7) == CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED) continue
                    val allDay = it.getInt(3) == 1
                    // A whole day is kept as midnight in UTC.
                    fun at(column: Int) = if (allDay) it.getLong(column).floorDiv(86_400_000L) else it.getLong(column)
                    add(OutsideEvent(calendar, it.getString(1).orEmpty().take(CalendarEvent.MAX_TITLE), it.getString(2).orEmpty().take(CalendarEvent.MAX_TITLE), allDay, at(4), at(5)))
                }
            }
        }.orEmpty()
    }

    // The files.

    private fun file() = AtomicFile(File(folder, "accounts.json"))
    private fun eventsFile(account: String) = AtomicFile(File(folder, "$account.json"))
    private fun AtomicFile.text() = runCatching { readFully().decodeToString() }.getOrNull()
    private fun AtomicFile.write(text: String) { folder.mkdirs(); val out = startWrite(); try { out.write(text.encodeToByteArray()); finishWrite(out) } catch (error: Exception) { failWrite(out); throw error } }

    private fun load(): Stored = runCatching {
        val json = JSONObject(file().text() ?: return@runCatching null)
        Stored(json.optBoolean("device"), json.getJSONArray("hidden").let { list -> List(list.length()) { list.getString(it) } }.toSet(), json.getJSONArray("accounts").objects { account ->
            Account(account.getString("id"), account.getString("address"), account.getString("user"), account.getString("secret"),
                account.getJSONArray("calendars").objects { Kept(it.getString("id"), it.getString("url"), it.getString("name"), it.getInt("colour"), it.getString("version")) }, account.getLong("updated"))
        })
    }.getOrNull() ?: Stored(false, emptySet(), emptyList())

    private fun save(all: Stored) = file().write(JSONObject().put("device", all.device).put("hidden", JSONArray(all.hidden)).put("accounts", JSONArray(all.accounts.map { account ->
        JSONObject().put("id", account.id).put("address", account.address).put("user", account.user).put("secret", account.secret).put("updated", account.updated)
            .put("calendars", JSONArray(account.calendars.map { JSONObject().put("id", it.id).put("url", it.url).put("name", it.name).put("colour", it.colour).put("version", it.version) }))
    })).toString())

    private fun loadEvents(account: String): Pair<String, List<OutsideEvent>> = runCatching {
        val json = JSONObject(eventsFile(account).text() ?: return@runCatching null)
        json.getString("stretch") to json.getJSONArray("events").objects { OutsideEvent(it.getString("calendar"), it.getString("title"), it.optString("place"), it.optBoolean("allDay"), it.getLong("start"), it.getLong("end")) }
    }.getOrNull() ?: ("" to emptyList())

    private fun saveEvents(account: String, stretch: String, events: List<OutsideEvent>) = eventsFile(account).write(JSONObject().put("stretch", stretch).put("events", JSONArray(events.map {
        JSONObject().put("calendar", it.calendar).put("title", it.title).put("place", it.place).put("allDay", it.allDay).put("start", it.start).put("end", it.end)
    })).toString())

    private fun <T> JSONArray.objects(read: (JSONObject) -> T) = List(length()) { read(getJSONObject(it)) }

    /** The password, readable only with a key that never leaves this device. */
    private object Secret {
        private const val ALIAS = "folio-calendars"; private const val STORE = "AndroidKeyStore"; private const val IV = 12
        private fun key(): SecretKey = (KeyStore.getInstance(STORE).apply { load(null) }.getKey(ALIAS, null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).run {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
            generateKey()
        }
        fun close(text: String): String = try { seal(text) } catch (error: java.security.GeneralSecurityException) {
            // A key the device can no longer use opens nothing either: a new one takes its place.
            if (error !is java.security.InvalidKeyException && error !is java.security.UnrecoverableKeyException) throw error
            KeyStore.getInstance(STORE).apply { load(null) }.deleteEntry(ALIAS); seal(text)
        }
        private fun seal(text: String): String = Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.ENCRYPT_MODE, key()); Base64.encodeToString(iv + doFinal(text.encodeToByteArray()), Base64.NO_WRAP) }
        fun open(text: String): String? = runCatching { val bytes = Base64.decode(text, Base64.NO_WRAP); Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV)); doFinal(bytes, IV, bytes.size - IV).decodeToString() } }.getOrNull()
    }

    companion object {
        private const val FRESH = 15 * 60_000L
        private const val MOST_CALENDARS = 50
        private const val MOST_EVENTS = 10_000
        /** For a calendar whose server gives it no colour. */
        private const val COLOUR = 0xFF5B7FA6.toInt()
        @Volatile private var one: OutsideCalendars? = null
        fun of(context: Context) = one ?: synchronized(this) { one ?: OutsideCalendars(context.applicationContext).also { one = it } }

        /** The days that are read: whole months, so that they are the same ones for a month. */
        private fun stretch(zone: ZoneId): Pair<Instant, Instant> = LocalDate.now(zone).withDayOfMonth(1).let { it.minusMonths(3).atStartOfDay(zone).toInstant() to it.plusMonths(13).atStartOfDay(zone).toInstant() }
    }
}
