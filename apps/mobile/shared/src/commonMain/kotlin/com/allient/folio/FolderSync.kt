package com.allient.folio

import kotlin.random.Random
import okio.ByteString.Companion.encodeUtf8

/**
 * Keeps the notes of several devices in step through a folder that another program (Syncthing) copies between them: one
 * file per note. This file holds the rules and knows nothing about Android; the platform gives it the library
 * ([SyncLibrary]), the folder ([SyncFolder]) and a memory of its own ([SyncMemory]).
 *
 * What it promises: no note is lost or deleted because of the folder. A note changed on two devices ends as two notes on
 * every device, and once nobody writes, every device stops writing.
 */

/**
 * What a version was made from: for each device, the number of the last change of that device in it (a version vector).
 * It tells a newer version of a note from one written without knowing this one, which file times cannot.
 *
 * A number is a count and, below it, [RANDOM_BITS] random bits ([after]), so two devices that came to share one id (a copy
 * of a device's private files) never give the same number to different versions, and each knows its own numbers.
 */
data class SyncClock(val counts: Map<String, Long> = emptyMap()) {
    /** Whether whoever wrote this had already seen [other]. */
    fun covers(other: SyncClock) = other.counts.all { (device, count) -> (counts[device] ?: 0) >= count }
    operator fun plus(other: SyncClock) = SyncClock((counts.keys + other.counts.keys).associateWith { maxOf(counts[it] ?: 0, other.counts[it] ?: 0) })
    fun ticked(device: String, count: Long) = SyncClock(counts + (device to (counts[device] ?: 0).let { if (count > it) count else after(it) }))

    companion object {
        private const val RANDOM_BITS = 20
        /** The number that follows [number]. */
        fun after(number: Long) = (((number shr RANDOM_BITS) + 1) shl RANDOM_BITS) + Random.nextLong(1L shl RANDOM_BITS)
    }
}

/** Digests of a note: [body] is what is written in it, [meta] its title, folder and favourite. Neither says when it was opened. */
data class SyncState(val body: String, val meta: String)

data class SyncVersion(val state: SyncState, val clock: SyncClock)

/** A file of the folder as a listing shows it. */
data class SyncFile(val name: String, val size: Long, val modified: Long)

/** Where a note is in the library: [folders] are names from the root down. */
data class SyncPlace(val title: String, val folders: List<String>, val favorite: Boolean, val updatedAt: Long)

/** What a note's file says about itself, readable without reading the note. */
data class SyncHeader(val noteId: String, val version: SyncVersion, val place: SyncPlace)

/** The last time a note and its file were in step. */
data class SyncRecord(
    val fileName: String,
    /** The note here then; null when it never was (a copy not written yet, or a stopped first pass). */
    val local: SyncState? = null,
    /** What the file said then. It may differ from [local]: another version of Folio may make other digests. */
    val file: SyncVersion? = null,
    /** Other versions this device kept as notes of their own, or found equal: not looked at again. */
    val seen: SyncClock = SyncClock(),
    /** For a copy made here, its body when it was made: every device that makes this copy makes the same one. */
    val copyBody: String? = null,
    /** What a pass was about to do; it settles where the note is if the pass was stopped half way. */
    val pending: SyncPending? = null,
    val missingSince: Long = 0,
    /** Seen in Trash before it was ever in step: once deleted for good, its file does not bring it back either. */
    val trashed: Boolean = false,
    /** When [local] was looked at, by this device's clock. */
    val at: Long = 0,
    /** What was in step before [local] took its place: a library that goes back to it was not written in. */
    val older: SyncVersions? = null,
    /** The last numbers this device gave its versions of the note, in a [SyncClock]. */
    val issued: List<Long> = emptyList(),
)

/** A note here and the version of its file that went with it. */
data class SyncVersions(val local: SyncState, val file: SyncVersion)

/**
 * [published]: [file] was being written from [local]. Otherwise [local] was being put in the library from [file].
 * [known] is the state to remember once done: not [local] where something written here is still to be published.
 */
data class SyncPending(val local: SyncState, val file: SyncVersion, val published: Boolean, val known: SyncState = local)

enum class SyncProblem { Damaged, Newer, Unreadable, Memory, Space, Media, TooLarge }

/** One file or note could not be handled; the others go on. */
class SyncFileProblem(val problem: SyncProblem, cause: Throwable? = null) : Exception("Folder sync: $problem", cause)

/** The note is open, or it or its file changed meanwhile: a later pass looks again. */
class SyncBusy : Exception("Folder sync: busy")

/**
 * The notes here, as they are stored: what is only in memory is not shown, because it may never reach the disk. Every
 * change is stored before it returns; one that could not be throws [SyncBusy].
 */
interface SyncLibrary {
    /** Every note and whether it is in Trash. */
    fun notes(): Map<String, Boolean>
    fun state(id: String): SyncState
    fun title(id: String): String
    /** Whether the note was surely written in since it was [before], at [time]: its own date says so, or this process saw it. */
    fun isEdited(id: String, before: SyncState, time: Long): Boolean
    /**
     * Puts the note of [file] in the library under [id], in place of the one there if it still is [expected] (null: there is
     * none). [keepPlace] keeps the title and folder it has here. With [keepOldAs] the replaced one stays as a note with
     * that id. [before] is called with the new state right before the library changes.
     */
    fun take(id: String, file: SyncFile, header: SyncHeader, expected: SyncState?, keepPlace: Boolean, keepOldAs: String?, before: (SyncState) -> Unit): Taken
    /** Gives the note the title, folder and favourite of [header]. */
    fun takePlace(id: String, header: SyncHeader, expected: SyncState, before: (SyncState) -> Unit): SyncState
    /** Adds the note of [file] as another note called [copyId]. Returns its state. */
    fun addCopy(copyId: String, file: SyncFile, header: SyncHeader): SyncState

    /** [state] of the note, and of the replaced one when it was kept. */
    class Taken(val state: SyncState, val old: SyncState?)
}

interface SyncFolder {
    fun list(): List<SyncFile>
    fun header(file: SyncFile): SyncHeader
    /**
     * Writes the note [id] as [name] in place of [replaces] (null: no file has the name). Throws [SyncBusy], leaving the folder as it
     * was, when the file there is no longer [replaces]. Never shows a half-written file under [name].
     */
    fun write(id: String, name: String, version: SyncVersion, replaces: SyncFile?): SyncFile
}

/** What this device remembers about the folder. Losing it is safe: [device] must then be a new one. */
interface SyncMemory {
    val device: String
    /** A number higher than every one before: [SyncClock.after] the last. */
    fun nextCount(): Long
    /** Gives this device a new [device]: another one writes with the same, or the library is not the one remembered. */
    fun renew()
    fun record(id: String): SyncRecord?
    fun put(id: String, record: SyncRecord)
}

class SyncReport {
    var taken = 0
    var written = 0
    var copies = 0
    /** Notes with something to take that wait, mostly because they are open. */
    var waiting = 0
    /** Something is to be looked at again in a while. */
    var again = false
    /** File or note names with what is wrong with them. */
    val problems = linkedMapOf<String, SyncProblem>()
    val changed get() = taken + written + copies > 0
}

object SyncNames {
    const val EXTENSION = ".folio"
    /** Syncthing neither copies nor lists files called so, so a half-written file never leaves the device; it also removes old ones. */
    const val TEMPORARY = "~syncthing~folio-"
    private const val MAX_TITLE_BYTES = 100
    private val ids = Regex("[0-9A-Za-z-]{1,64}")
    private val pattern = Regex("""^[^\[]*\[([0-9A-Za-z-]{1,64})]([\s\S]*)\.folio$""")

    /** A note's file: [exact] is the note's own, otherwise a second one some program made (`….sync-conflict-…`, `… (1)`). */
    class NoteFile(val id: String, val exact: Boolean)

    fun isUsable(id: String) = ids.matches(id)

    /** The name keeps the title the note had first: renaming a file others may be writing would make two of it. */
    fun file(title: String, id: String): String {
        var safe = title.replace('[', '(').replace(']', ')').toSafeFileName("Note").trimStart('.', '~', ' ').ifEmpty { "Note" }
        while (safe.encodeToByteArray().size > MAX_TITLE_BYTES) safe = safe.dropLast(if (safe.length > 1 && safe.last().isLowSurrogate()) 2 else 1)
        return "${safe.trimEnd()} [$id]$EXTENSION"
    }

    /** Null for what is not a note of ours: other files, and the temporary ones of Syncthing. */
    fun read(name: String): NoteFile? {
        if (name.startsWith(".") || name.startsWith("~")) return null
        val (id, rest) = pattern.matchEntire(name)?.destructured ?: return null
        return NoteFile(id, rest.isEmpty())
    }

    fun temporary() = "$TEMPORARY${newId()}.tmp"

    /** The id of the note that keeps [body], a version of [noteId]: the same on every device, so they make one copy, not one each. */
    fun copyId(noteId: String, body: String) = derivedId("$noteId/$body")

    fun derivedId(text: String): String {
        val hex = text.encodeUtf8().sha256().hex()
        return listOf(hex.substring(0, 8), hex.substring(8, 12), hex.substring(12, 16), hex.substring(16, 20), hex.substring(20, 32)).joinToString("-")
    }
}

/** One look at the folder and the library ([run]). Blocking: call it on a worker, one at a time. */
class FolderSync(
    private val library: SyncLibrary, private val folder: SyncFolder, private val memory: SyncMemory,
    private val now: () -> Long = ::nowMillis, private val checkActive: () -> Unit = {},
) {
    private class Files(var main: SyncFile? = null, val others: MutableList<SyncFile> = mutableListOf())
    private var report = SyncReport()
    private var files = emptyMap<String, Files>()
    private var notes = emptyMap<String, Boolean>()
    private var started = 0L

    /** [force] writes a missing file again at once instead of waiting [MISSING_WAIT]. */
    fun run(force: Boolean = false): SyncReport {
        report = SyncReport()
        val found = hashMapOf<String, Files>()
        folder.list().sortedBy { it.name }.forEach { file ->
            val name = SyncNames.read(file.name) ?: return@forEach
            val group = found.getOrPut(name.id) { Files() }
            if (name.exact && group.main == null) group.main = file else group.others += file
        }
        files = found
        started = now()
        notes = library.notes()
        (notes.keys + found.keys).sorted().forEach { id ->
            checkActive()
            val name = found[id]?.main?.name
            try {
                if (!SyncNames.isUsable(id)) return@forEach
                var steps = 0
                while (step(id, force) && steps++ < MAX_STEPS) checkActive()
                keepOthers(id)
            } catch (_: SyncBusy) { report.waiting++ }
            catch (error: SyncFileProblem) { report.problems[name ?: if (id in notes) library.title(id) else id] = error.problem }
        }
        // The copies made above get their files in this pass too.
        val made = library.notes().keys - notes.keys - found.keys
        notes = library.notes()
        made.sorted().forEach { id ->
            checkActive()
            try { step(id, force) } catch (_: SyncBusy) { report.waiting++ } catch (error: SyncFileProblem) { report.problems[library.title(id)] = error.problem }
        }
        return report
    }

    /** Brings one note and its file closer. True when there is more to do for it now. */
    private fun step(id: String, force: Boolean): Boolean {
        val trashed = notes[id]
        // In Trash here: neither written nor taken, whatever the others do with it.
        var record = memory.record(id)
        if (trashed == true) {
            if (record?.local == null && record?.trashed != true) memory.put(id, (record ?: SyncRecord(SyncNames.file(library.title(id), id))).copy(trashed = true))
            return false
        }
        // Deleted here for good: its file never brings it back.
        if (trashed == null && record.wasHere) return false
        val main = files[id]?.main
        val (source, header) = newest(id) ?: (null to null)

        if (trashed == null) {
            if (source == null || header == null) return false
            val state = library.take(id, source, header, null, keepPlace = false, keepOldAs = null) { pending(id, main!!.name, it, header.version, false) }.state
            // Written by whoever has this device's id too: the note is not known here.
            if (memory.device in header.version.clock.counts) memory.renew()
            memory.put(id, inStep(record, main!!.name, state, header.version))
            notes = notes + (id to false)
            report.taken++
            return true
        }

        val local = library.state(id)
        record?.pending?.let { pending ->
            val done = if (pending.published) header?.version == pending.file else local == pending.local
            record = if (done) inStep(record, record!!.fileName, pending.known, pending.file) else record!!.copy(pending = null)
            memory.put(id, record!!)
        }
        record?.let { known ->
            val was = known.local ?: return@let
            if (local.body == was.body || was.body == CHANGED || library.isEdited(id, was, known.at)) return@let
            // Not what was in step, and no sign that anybody wrote in it: the library may have gone back to an older state.
            record = if (known.older?.local?.body == local.body) known.copy(local = known.older.local, file = known.older.file, older = null)
            // Which state is newer cannot be told, so nothing is replaced: as a device that knows nothing yet, under a new id.
            else SyncRecord(known.fileName, issued = known.issued).also { memory.renew() }
            memory.put(id, record!!)
        }
        val known = record
        val before = known?.local
        val base = known?.file

        if (header == null || source == null) {
            if (known == null || before == null || base == null) {
                val copy = known?.copyBody
                publish(id, known, null, local, when (copy) { null -> tick(SyncClock()); local.body -> COPY; else -> tick(COPY) })
            } else if (local != before) publish(id, known, null, local, tick(base.clock + known.seen))
            else if (force || known.missingSince in 1..(now() - MISSING_WAIT)) publish(id, known, null, local, base.clock, base)
            else {
                // Another device may be just replacing it. Nothing is lost by waiting.
                if (known.missingSince == 0L) memory.put(id, known.copy(missingSince = now()))
                report.again = true
            }
            return false
        }

        val file = header.version
        if (known == null || before == null || base == null) {
            if (file.state.body == local.body) return sameBody(id, main!!.name, local, header, takePlace = true, SyncClock())
            keepAsCopy(id, source, header)
            if (memory.device in file.clock.counts) memory.renew()
            publish(id, known, main, local, tick(file.clock))
            return false
        }
        // Another device writes with this one's id: its versions say nothing about whether they know what was written here.
        val foreign = isForeign(known, base, file)
        if (foreign) memory.renew()

        val writtenHere = local.body != before.body
        if (file == base || !foreign && (base.clock.covers(file.clock) && (base.clock != file.clock || writtenHere))) {
            // Nothing new there. A file older than what this device knows was put back, or won a conflict it should not have.
            when {
                local != before -> publish(id, known, main, local, tick(base.clock + known.seen))
                file != base || source != main -> publish(id, known, main, local, base.clock, base)
                known.missingSince != 0L -> memory.put(id, known.copy(missingSince = 0))
            }
            return false
        }

        val placeHere = local.meta != before.meta
        val placeThere = file.state.meta != base.state.meta
        if (file.state.body == local.body) return sameBody(id, main!!.name, local, header, placeThere || !placeHere, known.seen)
        // The same version in other words: two devices made the same copy.
        if (file.clock == base.clock && !foreign) return sameBody(id, main!!.name, local, header, !placeHere, known.seen)
        if (file.state.body == base.state.body) {
            // Only its place changed there.
            fun remembered(state: SyncState) = SyncState(if (writtenHere) CHANGED else state.body, if (placeHere) CHANGED else state.meta)
            val state = if (placeThere && !placeHere && file.state.meta != local.meta) library.takePlace(id, header, local) { pending(id, main!!.name, it, file, false, remembered(it)) } else local
            memory.put(id, inStep(known, main!!.name, remembered(state), file))
            return writtenHere || placeHere
        }
        if (!writtenHere && !(foreign && base.clock.covers(file.clock))) {
            // Without this device's version in it, it was written by someone who had not seen that one: both stay.
            val diverged = foreign || !(file.clock.covers(base.clock) && file.clock != base.clock)
            val copyId = if (diverged) SyncNames.copyId(id, base.state.body).takeUnless(::exists) else null
            val keepPlace = placeHere && !placeThere && !diverged
            val title = library.title(id)
            fun remembered(state: SyncState) = if (keepPlace) state.copy(meta = CHANGED) else state
            val taken = library.take(id, source, header, local, keepPlace, copyId) { pending(id, main!!.name, it, file, false, remembered(it)) }
            taken.old?.let { copied(copyId!!, title, it) }
            memory.put(id, inStep(known, main!!.name, remembered(taken.state), file, if (diverged) known.seen + base.clock else known.seen))
            report.taken++
            return keepPlace
        }
        // Written on both sides: the one here keeps its name, the other becomes a note of its own.
        keepAsCopy(id, source, header)
        publish(id, known, main, local, tick(base.clock + known.seen + file.clock))
        return false
    }

    /**
     * Whether another device wrote under this one's id, so that neither of [base] and [file] tells whether it knows the other:
     * for one id, one has a number given here and the other a number never given here. The other device sees the same from
     * its side, so each keeps its own.
     */
    private fun isForeign(known: SyncRecord, base: SyncVersion, file: SyncVersion) =
        (file.clock == base.clock && file.state.body != base.state.body && file.clock != COPY) || isForeign(known.issued, base.clock, file.clock)

    private fun isForeign(issued: List<Long>, base: SyncClock, file: SyncClock) =
        file.counts.any { (device, number) -> base.counts[device].let { it != null && it != number && (it in issued) != (number in issued) } }

    /** The record once [local] and [file] go together. */
    private fun inStep(known: SyncRecord?, name: String, local: SyncState, file: SyncVersion, seen: SyncClock = known?.seen ?: SyncClock()): SyncRecord {
        val was = known?.local
        val base = known?.file
        val older = if (was != null && base != null && was.body != CHANGED && was.body != local.body) SyncVersions(was, base) else known?.older
        return SyncRecord(name, local, file, seen, at = started, older = older, issued = known?.issued.orEmpty())
    }

    private fun sameBody(id: String, name: String, local: SyncState, header: SyncHeader, takePlace: Boolean, seen: SyncClock): Boolean {
        val file = header.version
        val state = if (takePlace && local.meta != file.state.meta) library.takePlace(id, header, local) { pending(id, name, it, file, false) } else local
        val publishes = !takePlace && local.meta != file.state.meta
        memory.put(id, inStep(memory.record(id), name, if (publishes) state.copy(meta = CHANGED) else state, file, seen))
        return publishes
    }

    /** The note's own file, or a conflict copy of it that was written later, knowing it. */
    private fun newest(id: String): Pair<SyncFile, SyncHeader>? {
        val group = files[id] ?: return null
        val issued = memory.record(id)?.issued.orEmpty()
        var best = (group.main ?: return null).let { it to header(id, it) }
        group.others.forEach { file ->
            val other = try { header(id, file) } catch (_: SyncFileProblem) { return@forEach }
            val clock = best.second.version.clock
            if (other.version.clock != clock && other.version.clock.covers(clock) && !isForeign(issued, clock, other.version.clock)) best = file to other
        }
        return best
    }

    /** Conflict copies of a note's file become notes, once, unless what they say is in the note already. */
    private fun keepOthers(id: String) {
        val group = files[id] ?: return
        val record = memory.record(id)
        if (group.others.isEmpty() || notes[id] == true || (notes[id] == null && record.wasHere)) return
        val main = group.main?.let { header(id, it).version }
        val local = if (notes[id] == false) library.state(id) else null
        var known = (record?.file?.clock ?: SyncClock()) + (record?.seen ?: SyncClock()) + (main?.clock ?: SyncClock())
        group.others.forEach { file ->
            val header = try { header(id, file) } catch (error: SyncFileProblem) { report.problems[file.name] = error.problem; return@forEach }
            val version = header.version
            if (known.covers(version.clock) && !isForeign(record?.issued.orEmpty(), known, version.clock)) return@forEach
            if (version.state.body != local?.body && version.state.body != main?.state?.body) keepAsCopy(id, file, header)
            known += version.clock
            memory.record(id)?.let { memory.put(id, it.copy(seen = it.seen + version.clock)) }
        }
    }

    private fun header(id: String, file: SyncFile) = folder.header(file).also { if (it.noteId != id) throw SyncFileProblem(SyncProblem.Damaged) }

    private fun keepAsCopy(id: String, file: SyncFile, header: SyncHeader) {
        val copyId = SyncNames.copyId(id, header.version.state.body)
        if (exists(copyId)) return
        copied(copyId, header.place.title, library.addCopy(copyId, file, header))
    }

    private fun copied(copyId: String, title: String, state: SyncState) {
        memory.put(copyId, SyncRecord(SyncNames.file(title, copyId), copyBody = state.body))
        report.copies++
    }

    /** Here, in Trash, deleted here before, or on its way in a file of its own. */
    private fun exists(id: String) = id in library.notes() || memory.record(id).wasHere || files[id]?.main != null

    private val SyncRecord?.wasHere get() = this != null && (local != null || trashed)

    private fun tick(clock: SyncClock) = clock.ticked(memory.device, memory.nextCount())

    private fun pending(id: String, name: String, local: SyncState, file: SyncVersion, published: Boolean, known: SyncState = local) {
        val record = memory.record(id) ?: SyncRecord(name)
        val number = if (published) file.clock.counts[memory.device] else null
        val issued = if (number == null || number in record.issued) record.issued else (record.issued + number).takeLast(MAX_ISSUED)
        memory.put(id, record.copy(pending = SyncPending(local, file, published, known), issued = issued))
    }

    private fun publish(id: String, record: SyncRecord?, main: SyncFile?, local: SyncState, clock: SyncClock, version: SyncVersion = SyncVersion(local, clock)) {
        val name = main?.name ?: record?.fileName ?: SyncNames.file(library.title(id), id)
        pending(id, name, local, version, true)
        folder.write(id, name, version, main)
        memory.put(id, inStep(memory.record(id), name, local, version))
        report.written++
    }

    companion object {
        /** How long a file must be gone before it is written again. */
        const val MISSING_WAIT = 10 * 60_000L
        private const val MAX_STEPS = 4
        private const val MAX_ISSUED = 64
        /** A digest no note has: what changed here since is still to be written. */
        private const val CHANGED = ""
        /** The first version of a copy, the same whichever device makes it. */
        private val COPY = SyncClock(mapOf("copy" to 1L))
    }
}

/** [SyncHeader] and [SyncRecord] as text. */
object SyncJson {
    const val VERSION = 1
    private const val MAX_DEVICES = 1000
    private const val MAX_FOLDERS = 200
    private const val MAX_COUNT = 1L shl 61

    /** The `sync` object of a synced file's manifest. */
    fun header(header: SyncHeader): String = JsonWriter(StringBuilder()).beginObject().field("version", VERSION).field("id", header.noteId)
        .version(header.version).field("title", header.place.title).field("favorite", header.place.favorite).field("updatedAt", header.place.updatedAt)
        .name("folders").beginArray().also { json -> header.place.folders.forEach { json.string(it) } }.endArray().endObject().out.toString()

    /** Files come from outside: everything is checked. */
    fun readHeader(json: JObject): SyncHeader {
        val version = json.getInt("version")
        if (version > VERSION) throw SyncFileProblem(SyncProblem.Newer)
        val id = json.getString("id")
        check(version == VERSION && SyncNames.isUsable(id))
        val folders = json.getArray("folders").let { list -> List(list.length) { cleanName(list.getString(it)) } }.filter { it.isNotEmpty() }
        check(folders.size <= MAX_FOLDERS)
        return SyncHeader(id, readVersion(json), SyncPlace(cleanName(json.getString("title")), folders, json.optBoolean("favorite"), json.optLong("updatedAt").coerceAtLeast(0)))
    }

    private fun cleanName(text: String) = text.map { if (it.isISOControl()) ' ' else it }.joinToString("").take(1000)

    fun record(record: SyncRecord): String {
        val json = JsonWriter(StringBuilder()).beginObject().field("file", record.fileName).field("missing", record.missingSince).field("trashed", record.trashed)
            .field("at", record.at)
        record.copyBody?.let { json.field("copy", it) }
        json.name("issued").beginArray().also { list -> record.issued.forEach { list.string(it.toString()) } }.endArray()
        record.older?.let { json.name("older").beginObject().name("local").state(it.local).version(it.file).endObject() }
        json.name("seen").clock(record.seen)
        record.local?.let { json.name("local").state(it) }
        record.file?.let { json.name("version").beginObject().version(it).endObject() }
        record.pending?.let { json.name("pending").beginObject().field("published", it.published).name("local").state(it.local).name("known").state(it.known).version(it.file).endObject() }
        return json.endObject().out.toString()
    }

    fun readRecord(text: String): SyncRecord = NotebookJsonReader().metadata(text).let { json ->
        SyncRecord(json.getString("file"), json.optObject("local")?.let(::readState), json.optObject("version")?.let(::readVersion), readClock(json.getObject("seen")),
            if (json.has("copy")) json.getString("copy") else null,
            json.optObject("pending")?.let { SyncPending(readState(it.getObject("local")), readVersion(it), it.optBoolean("published"), readState(it.getObject("known"))) }, json.optLong("missing"), json.optBoolean("trashed"), json.optLong("at"),
            json.optObject("older")?.let { SyncVersions(readState(it.getObject("local")), readVersion(it)) }, json.getArray("issued").let { list -> List(list.length) { list.getString(it).toLong() } })
    }

    private fun JsonWriter.state(state: SyncState) = beginObject().field("body", state.body).field("meta", state.meta).endObject()
    private fun JsonWriter.clock(clock: SyncClock) = beginObject().also { json -> clock.counts.entries.sortedBy { it.key }.forEach { json.field(it.key, it.value) } }.endObject()
    private fun JsonWriter.version(version: SyncVersion) = name("state").state(version.state).name("clock").clock(version.clock)
    private fun readState(json: JObject) = SyncState(json.getString("body"), json.getString("meta"))
    private fun readVersion(json: JObject) = SyncVersion(readState(json.getObject("state")), readClock(json.getObject("clock")))
    private fun readClock(json: JObject): SyncClock {
        val devices = json.keys()
        check(devices.size <= MAX_DEVICES)
        return SyncClock(devices.associateWith { device -> json.getLong(device).also { check(it in 1..MAX_COUNT && SyncNames.isUsable(device)) } })
    }
}
