package com.allient.folio

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The rules of the sync folder, on devices and a Syncthing made of maps. */
class FolderSyncTest {
    private companion object { const val WORLDS = 5000 }

    /** A note: each thing written in it is a word of its own, so a lost one shows. */
    private data class Note(val words: List<String>, val title: String, val folders: List<String> = emptyList(), val trashed: Boolean = false, val openedAt: Int = 0, val changedAt: Long = 0)
    private data class Content(val header: SyncHeader, val words: List<String>, val damaged: Boolean = false)
    /** A file as Syncthing knows it on one device; [content] is null once deleted. */
    private data class Replica(val content: Content?, val versions: Map<String, Int>, val modified: Long)
    private class Stopped : Exception()
    private class NotStored : Exception()

    private class World(val random: Random = Random(1), val syncthing: Boolean = true) {
        var time = 1_000L
        var words = 0
        val devices = mutableListOf<Device>()
        fun device(name: String, digest: String = "") = Device(this, name, digest).also { devices += it }

        /** Syncthing from one device to another. A file changed on both keeps the later one and the other as a conflict file. */
        fun copy(from: Device, to: Device) {
            from.files.keys.toList().forEach { name ->
                val theirs = from.files.getValue(name)
                val mine = to.files[name]
                fun covers(a: Map<String, Int>, b: Map<String, Int>) = b.all { (a[it.key] ?: 0) >= it.value }
                if (mine == null || (covers(theirs.versions, mine.versions) && theirs.versions != mine.versions)) { to.files[name] = theirs; return@forEach }
                if (covers(mine.versions, theirs.versions)) return@forEach
                val merged = (mine.versions.keys + theirs.versions.keys).associateWith { maxOf(mine.versions[it] ?: 0, theirs.versions[it] ?: 0) }
                val wins = mine.content == null || theirs.content != null && theirs.modified > mine.modified
                if (syncthing && mine.content != null && theirs.content != null && mine.content != theirs.content && wins)
                    to.files[name.removeSuffix(".folio") + ".sync-conflict-20260101-${100000 + time++}-${to.name.uppercase()}.folio"] = Replica(mine.content, mapOf(to.name to 1), mine.modified)
                // The other device finds the conflict itself when it hears of the merged version; here it only gets the winner.
                if (wins) to.files[name] = theirs.copy(versions = merged)
                else if (!syncthing) to.files[name] = mine.copy(versions = merged)
            }
        }

        fun settle(rounds: Int = 12) = repeat(rounds) {
            time += FolderSync.MISSING_WAIT + 1
            devices.forEach { it.open = null; it.sync() }
            devices.forEach { a -> devices.forEach { b -> if (a !== b) copy(a, b) } }
        }

        fun assertSettled() {
            settle()
            val before = devices.map { it.notes.toMap() to it.files.toMap() }
            repeat(3) {
                time += FolderSync.MISSING_WAIT + 1
                devices.forEach { device -> device.sync().let { assertFalse(it.changed, "${device.name} still changes things"); assertEquals(0, it.waiting) } }
                devices.forEach { a -> devices.forEach { b -> if (a !== b) copy(a, b) } }
            }
            assertEquals(before, devices.map { it.notes.toMap() to it.files.toMap() })
        }
    }

    private class Device(val world: World, val name: String, val digest: String) : SyncLibrary, SyncFolder, SyncMemory {
        val notes = linkedMapOf<String, Note>()
        /** What is on the disk; [notes] is what the app shows. */
        var disk = mapOf<String, Note>()
        var older = mapOf<String, Note>()
        /** Saves fail: changes stay in memory. */
        var failing = false
        val files = linkedMapOf<String, Replica>()
        val records = hashMapOf<String, SyncRecord>()
        var count = 0L
        var open: String? = null
        /** Stops the pass after this many more changes, as a killed app does. */
        var stopAfter = Int.MAX_VALUE
        /** Runs right before a file is replaced. */
        var beforeWrite: () -> Unit = {}

        fun sync(force: Boolean = false): SyncReport { save(); world.time++; return FolderSync(this, this, this, now = { world.time }).run(force) }
        fun save() { if (!failing && disk != notes) { older = disk; disk = notes.toMap() } }
        /** The process dies: what was only in memory is gone. */
        fun kill() { notes.clear(); notes.putAll(disk) }
        /** The disk loses its last save, as a power cut can do. */
        fun goBack(newNotes: Boolean = true) { disk = if (newNotes) older else disk + older.filterKeys { it in disk }; kill() }
        fun create(id: String, title: String = "Note"): String { notes[id] = Note(listOf(word()), title, changedAt = ++world.time); return id }
        fun word() = "$name${world.words++}"
        fun write(id: String) = word().also { new -> notes[id] = notes.getValue(id).let { it.copy(words = it.words + new, changedAt = ++world.time) } }
        fun edit(id: String, change: (Note) -> Note) { notes[id] = change(notes.getValue(id)) }
        fun live() = notes.filterValues { !it.trashed }
        fun allWords() = live().values.flatMapTo(hashSetOf()) { it.words }
        /** The notes without their dates, to compare devices. */
        fun plain() = notes.mapValues { it.value.copy(changedAt = 0) }
        private fun stopPoint() { if (stopAfter-- <= 0) throw Stopped() }
        private fun stateOf(note: Note) = SyncState(digest + note.words.joinToString(","), digest + "${note.title}/${note.folders}")

        override fun notes(): Map<String, Boolean> { save(); if (disk != notes) throw NotStored(); return notes.mapValues { it.value.trashed } }
        override fun isEdited(id: String, before: SyncState, time: Long) = notes.getValue(id).changedAt >= time
        /** A change of the library: in memory first, then on the disk, or not. */
        private fun stored(change: () -> Unit) { change(); if (failing) throw SyncBusy(); stopPoint(); save(); stopPoint() }
        override fun state(id: String) = stateOf(notes.getValue(id))
        override fun title(id: String) = notes.getValue(id).title
        private fun changing(id: String, expected: SyncState?) {
            if (open == id || notes[id]?.let(::stateOf) != expected) throw SyncBusy()
        }
        private fun read(file: SyncFile) = files.getValue(file.name).content!!.also { if (it.damaged) throw SyncFileProblem(SyncProblem.Damaged) }
        override fun take(id: String, file: SyncFile, header: SyncHeader, expected: SyncState?, keepPlace: Boolean, keepOldAs: String?, before: (SyncState) -> Unit): SyncLibrary.Taken {
            val old = notes[id]
            changing(id, expected)
            val new = Note(read(file).words, if (keepPlace) old!!.title else header.place.title, if (keepPlace) old!!.folders else header.place.folders, openedAt = old?.openedAt ?: 0, changedAt = world.time)
            before(stateOf(new))
            stopPoint()
            val kept = keepOldAs?.let { old!!.copy(title = "${old.title} ($name)", changedAt = world.time) }
            stored { notes[id] = new; kept?.let { notes[keepOldAs] = it } }
            return SyncLibrary.Taken(stateOf(new), kept?.let(::stateOf))
        }
        override fun takePlace(id: String, header: SyncHeader, expected: SyncState, before: (SyncState) -> Unit): SyncState {
            changing(id, expected)
            val new = notes.getValue(id).copy(title = header.place.title, folders = header.place.folders)
            before(stateOf(new)); stopPoint()
            stored { notes[id] = new }
            return stateOf(new)
        }
        override fun addCopy(copyId: String, file: SyncFile, header: SyncHeader): SyncState {
            val new = Note(read(file).words, "${header.place.title} ($name)", header.place.folders, changedAt = world.time)
            stopPoint()
            stored { notes[copyId] = new }
            return stateOf(new)
        }

        override fun list() = files.filterValues { it.content != null }.map { (name, file) -> SyncFile(name, file.content.hashCode().toLong(), file.modified) }
        override fun header(file: SyncFile) = files.getValue(file.name).content!!.also { if (it.damaged && it.words.isEmpty()) throw SyncFileProblem(SyncProblem.Damaged) }.header
        override fun write(id: String, name: String, version: SyncVersion, replaces: SyncFile?): SyncFile {
            stopPoint()
            beforeWrite()
            if (list().firstOrNull { it.name == name } != replaces) throw SyncBusy()
            val note = notes.getValue(id)
            put(name, Content(SyncHeader(id, version, SyncPlace(note.title, note.folders, false, 0)), note.words))
            stopPoint()
            return list().first { it.name == name }
        }
        fun put(name: String, content: Content?) { files[name] = Replica(content, files[name]?.versions.orEmpty().let { it + (this.name to (it[this.name] ?: 0) + 1) }, world.time++) }

        var deviceId = name
        override val device get() = deviceId
        override fun nextCount() = SyncClock.after(count).also { count = it }
        override fun renew() { deviceId = "$name-${world.time++}" }
        override fun record(id: String) = records[id]
        // Through text, as the app keeps them.
        override fun put(id: String, record: SyncRecord) { stopPoint(); records[id] = SyncJson.readRecord(SyncJson.record(record)).also { assertEquals(record, it) } }
    }

    @Test fun aNoteTravelsAndItsChangesReplaceIt() {
        val world = World(); val a = world.device("a"); val b = world.device("b")
        a.create("n1", "Física: 1/2")
        world.assertSettled()
        assertEquals(a.plain(), b.plain())
        assertEquals(listOf("Física_ 1_2 [n1].folio"), a.files.keys.toList())
        b.write("n1"); b.edit("n1") { it.copy(title = "Other", folders = listOf("School", "Maths")) }
        world.assertSettled()
        assertEquals(1, a.notes.size)
        assertEquals(b.plain(), a.plain())
        // The file keeps its first name.
        assertEquals(1, a.files.size)
    }

    @Test fun nothingIsWrittenWhenNothingChangedOrANoteWasOnlyOpened() {
        val world = World(); val a = world.device("a"); a.create("n1")
        assertEquals(1, a.sync().written)
        a.edit("n1") { it.copy(openedAt = 9) }
        assertFalse(a.sync().changed)
    }

    @Test fun aNoteWrittenOnBothSidesBecomesTheSameTwoNotesEverywhere() {
        for (syncthing in listOf(true, false)) {
            val world = World(syncthing = syncthing); val a = world.device("a"); val b = world.device("b")
            a.create("n1"); world.settle()
            a.write("n1"); b.write("n1")
            world.assertSettled()
            assertEquals(2, a.notes.size, "syncthing=$syncthing")
            assertEquals(a.plain(), b.plain())
            assertEquals(3, a.allWords().size)
        }
    }

    @Test fun theNoteHereKeepsItsNameWhenTheOtherVersionArrives() {
        val world = World(); val a = world.device("a"); val b = world.device("b")
        a.create("n1"); world.settle()
        b.write("n1"); b.sync(); world.copy(b, a)
        val mine = a.write("n1")
        assertEquals(1, a.sync().copies)
        assertTrue(mine in a.notes.getValue("n1").words)
        assertEquals("Note (a)", a.notes.filterKeys { it != "n1" }.values.single().title)
        world.assertSettled()
        assertEquals(2, b.notes.size)
    }

    @Test fun aRenameThereAndWritingHereAreOneNote() {
        val world = World(); val a = world.device("a"); val b = world.device("b")
        a.create("n1"); world.settle()
        a.edit("n1") { it.copy(title = "New name") }; a.sync()
        val word = b.write("n1")
        world.copy(a, b)
        world.assertSettled()
        assertEquals(1, b.notes.size)
        assertEquals("New name", a.notes.getValue("n1").title)
        assertTrue(word in a.notes.getValue("n1").words)
    }

    @Test fun trashAndDeletingStayOnTheirDevice() {
        val world = World(); val a = world.device("a"); val b = world.device("b")
        a.create("n1"); world.settle()
        a.edit("n1") { it.copy(trashed = true) }
        val word = b.write("n1")
        world.assertSettled()
        assertTrue(a.notes.getValue("n1").trashed)
        assertFalse(word in a.notes.getValue("n1").words)
        assertFalse(b.notes.getValue("n1").trashed)
        // Out of Trash again it catches up.
        a.edit("n1") { it.copy(trashed = false) }
        world.assertSettled()
        assertTrue(word in a.notes.getValue("n1").words)
        a.notes.remove("n1")
        b.write("n1")
        world.assertSettled()
        assertTrue(a.notes.isEmpty())
        assertEquals(1, b.live().size)
    }

    @Test fun aNoteInTrashBeforeItsFileCameStaysDeleted() {
        val world = World(); val a = world.device("a"); val b = world.device("b")
        a.create("n1"); a.sync()
        b.notes["n1"] = a.notes.getValue("n1").copy(trashed = true)
        world.assertSettled()
        b.notes.remove("n1")
        world.assertSettled()
        assertTrue(b.notes.isEmpty())
        assertEquals(1, a.notes.size)
    }

    @Test fun aRemovedFileNeverRemovesANoteAndIsWrittenAgainAfterAWhile() {
        val world = World(); val a = world.device("a"); val b = world.device("b")
        a.create("n1"); world.settle()
        val file = a.files.keys.single()
        a.put(file, null); world.copy(a, b)
        assertTrue(b.sync().let { it.again && !it.changed })
        assertEquals(1, b.notes.size)
        world.time += FolderSync.MISSING_WAIT + 1
        assertEquals(1, b.sync().written)
        world.assertSettled()
        a.put(file, null)
        assertEquals(1, a.sync(force = true).written)
        world.assertSettled()
        assertEquals(1, a.notes.size)
    }

    @Test fun aDamagedFileIsNeverWrittenOver() {
        val world = World(); val a = world.device("a"); val b = world.device("b")
        a.create("n1"); a.create("n2"); world.settle()
        val name = a.files.keys.first { "[n1]" in it }
        b.write("n1"); b.sync()
        val bad = b.files.getValue(name).content!!.copy(damaged = true)
        a.put(name, bad); a.write("n2")
        val before = a.notes.getValue("n1")
        val report = a.sync()
        assertEquals(mapOf(name to SyncProblem.Damaged), report.problems.toMap())
        assertEquals(1, report.written)
        assertEquals(before, a.notes.getValue("n1"))
        a.put(name, bad.copy(words = emptyList())); a.write("n1")
        assertEquals(SyncProblem.Damaged, a.sync().problems[name])
        assertTrue(a.files.getValue(name).content!!.damaged)
    }

    @Test fun anOpenNoteWaits() {
        val world = World(); val a = world.device("a"); val b = world.device("b")
        a.create("n1"); world.settle()
        val word = b.write("n1"); b.sync(); world.copy(b, a)
        a.open = "n1"
        assertEquals(1, a.sync().waiting)
        assertFalse(word in a.allWords())
        a.open = null
        assertEquals(1, a.sync().taken)
        assertTrue(word in a.allWords())
    }

    @Test fun aFileThatChangesWhileItIsReplacedIsLeftAlone() {
        val world = World(); val a = world.device("a"); val b = world.device("b")
        a.create("n1"); world.settle()
        val theirs = b.write("n1"); b.sync()
        a.write("n1")
        a.beforeWrite = { a.beforeWrite = {}; world.copy(b, a) }
        assertEquals(1, a.sync().waiting)
        world.assertSettled()
        assertTrue(theirs in a.allWords() && theirs in b.allWords())
        assertEquals(2, a.notes.size)
    }

    @Test fun anOldFilePutBackDoesNotReplaceANewerNote() {
        val world = World(); val a = world.device("a"); val b = world.device("b")
        a.create("n1"); world.settle()
        val name = a.files.keys.single(); val old = a.files.getValue(name).content
        val word = a.write("n1"); world.settle()
        b.put(name, old)
        world.assertSettled()
        assertEquals(1, a.notes.size)
        assertTrue(word in a.allWords() && word in b.allWords())
    }

    @Test fun aNewDeviceTakesWhatIsThereOnce() {
        val world = World(); val a = world.device("a"); val b = world.device("b")
        a.create("n1"); world.settle()
        a.write("n1"); b.write("n1")
        world.assertSettled()
        val c = world.device("c")
        world.assertSettled()
        assertEquals(a.plain(), c.plain())
    }

    @Test fun forgettingEverythingLosesNothing() {
        val world = World(); val a = world.device("a"); val b = world.device("b")
        a.create("n1"); a.create("n2"); world.settle()
        world.devices.remove(a)
        val again = Device(world, "a2", "").also { it.notes.putAll(a.notes); it.files.putAll(a.files) }
        world.devices += again
        val word = again.write("n2"); val other = b.write("n2")
        world.assertSettled()
        assertEquals(b.plain(), again.plain())
        assertTrue(b.allWords().containsAll(listOf(word, other)))
        // The version in the folder is kept too: without its records this device cannot know that its note came from it.
        assertEquals(4, b.notes.size)
    }

    /** A second device with everything the first has, its sync id too: some programs that move a phone copy private files. */
    private fun World.clone(a: Device, name: String): Device = device(name, a.digest).also { b ->
        b.deviceId = a.deviceId; b.count = a.count
        a.save(); b.notes.putAll(a.notes); b.save(); b.records.putAll(a.records); b.files.putAll(a.files)
    }

    @Test fun twoDevicesWithOneIdKeepWhatBothWrote() {
        for (syncthing in listOf(true, false)) for (more in 0..2) {
            val world = World(syncthing = syncthing); val a = world.device("a")
            a.create("n1"); a.create("n2"); world.settle()
            val b = world.clone(a, "b")
            // The numbers of their versions meet, or one is ahead.
            repeat(more) { a.write("n2"); a.sync() }
            val mine = a.write("n1"); val theirs = b.write("n1")
            world.assertSettled()
            val later = a.write("n1"); val after = b.write("n1")
            world.assertSettled()
            for (device in listOf(a, b)) assertTrue(device.allWords().containsAll(listOf(mine, theirs, later, after)), "syncthing=$syncthing more=$more: ${device.notes}")
        }
    }

    /** Random writing, renaming, moving, Trash, slow copies, open notes, stopped passes, lost files, two to four devices. */
    @Test fun devicesAlwaysAgreeInTheEndAndNothingWrittenIsLost() {
        var conflicts = 0
        repeat(3000) { seed ->
            val random = Random(seed)
            val world = World(random, syncthing = seed % 4 != 0)
            val digests = if (seed % 5 == 0) listOf("", "old:", "", "old:") else List(4) { "" }
            val devices = List(2 + seed % 3) { world.device("dev$it", digests[it]) }
            val trash = seed % 2 == 0
            val written = hashSetOf<String>()
            var edits = 0
            // Most worlds start with notes everybody has, so that devices meet over them.
            if (seed % 3 != 0) { repeat(2) { written += devices[0].notes.getValue(devices[0].create("note${world.words}", "S$it")).words }; world.settle(4) }
            repeat(8 + random.nextInt(50)) {
                world.time += random.nextLong(FolderSync.MISSING_WAIT / 2)
                val device = devices.random(random)
                val id = device.live().keys.randomOrNull(random)
                when (random.nextInt(16)) {
                    0 -> { val new = device.create("note${world.words}", "T${random.nextInt(3)}"); written += device.notes.getValue(new).words; edits++ }
                    1, 2, 3, 4 -> if (id != null) { written += device.write(id); edits++ }
                    5 -> if (id != null) { device.edit(id) { it.copy(title = "T${random.nextInt(9)}") }; edits++ }
                    6 -> if (id != null) { device.edit(id) { it.copy(folders = listOf("F${random.nextInt(3)}")) }; edits++ }
                    7 -> if (trash && id != null) device.edit(id) { it.copy(trashed = true) }
                    8 -> device.open = id
                    9 -> device.files.keys.randomOrNull(random)?.let { if (random.nextInt(4) == 0) device.put(it, null) }
                    10 -> { device.stopAfter = random.nextInt(5); try { device.sync() } catch (_: Stopped) {}; device.stopAfter = Int.MAX_VALUE }
                    11, 12 -> device.sync(force = random.nextInt(5) == 0)
                    else -> world.copy(device, devices.random(random).takeIf { it !== device } ?: return@repeat)
                }
            }
            try {
                world.assertSettled()
                if (!trash) {
                    devices.forEach { assertEquals(written, it.allWords(), "${it.name} lost something") }
                    val all = devices.map { device -> device.notes.mapValues { (_, note) -> Triple(note.words, note.title, note.folders) } }
                    all.forEach { assertEquals(all[0], it) }
                } else {
                    // What one device put in Trash is still on the others that had it, or in that Trash.
                    val everywhere = devices.flatMapTo(hashSetOf()) { device -> device.notes.values.flatMap { it.words } }
                    assertEquals(written, everywhere)
                }
                val copies = devices.maxOf { device -> device.notes.keys.count { !it.startsWith("note") } }
                assertTrue(copies <= edits, "$copies copies of $edits edits")
                conflicts += copies
            } catch (error: Throwable) { throw AssertionError("seed $seed: ${error.message}", error) }
        }
        assertTrue(conflicts > 500, "too few conflicts to mean anything: $conflicts")
    }

    /**
     * Everything that goes wrong at once: devices sharing one id, saves that fail until the process dies, passes killed at
     * every step, a disk that loses its last save, conflict files. Whatever once was on a disk stays in a live note somewhere.
     */
    @Test fun whatWasStoredOnceSurvivesSharedIdsFailedSavesAndKills() {
        var clones = 0; var kills = 0; var lostSaves = 0; var backs = 0
        repeat(WORLDS) { seed ->
            val random = Random(seed + 1_000_000)
            val world = World(random, syncthing = seed % 4 != 0)
            repeat(1 + seed % 3) { world.device("dev$it") }
            repeat(2) { world.devices[0].create("note${world.words}", "S$it") }
            if (seed % 3 != 0) world.settle(4)
            var stored = setOf<String>()
            // A whole note missing after the disk went back looks as deleted there, so these worlds only have to settle.
            val vanish = seed % 5 == 0
            fun note() { world.devices.forEach { it.save() }; stored = stored + world.devices.flatMap { device -> device.disk.values.flatMap { it.words } } }
            note()
            repeat(10 + random.nextInt(50)) {
                world.time += random.nextLong(FolderSync.MISSING_WAIT / 2)
                val device = world.devices.random(random)
                val id = device.live().keys.randomOrNull(random)
                when (random.nextInt(18)) {
                    0 -> device.create("note${world.words}", "T${random.nextInt(3)}")
                    1, 2, 3, 4 -> if (id != null) device.write(id)
                    5 -> if (id != null) device.edit(id) { it.copy(title = "T${random.nextInt(9)}", changedAt = ++world.time) }
                    6 -> if (world.devices.size < 5) { world.clone(device, "dev${world.devices.size}"); clones++ }
                    7 -> device.failing = true
                    8 -> { if (device.disk != device.notes) lostSaves++; device.kill(); device.failing = false }
                    9 -> if (random.nextInt(3) == 0 && !device.failing) {
                        device.save(); device.goBack(newNotes = vanish); backs++
                        // What the disk itself lost can come back only from another library or from this device's folder.
                        stored = stored intersect (world.devices.flatMap { it.allWords() } + device.files.values.flatMap { it.content?.words.orEmpty() }).toSet()
                        // The app looks at the folder when it starts. An edit made before that look, on the older note, could not be told apart.
                        device.sync()
                    }
                    10, 11 -> { device.stopAfter = random.nextInt(16); try { device.sync() } catch (_: Stopped) { kills++; device.kill() } catch (_: NotStored) {}; device.stopAfter = Int.MAX_VALUE }
                    12, 13, 14 -> try { device.sync(force = random.nextInt(5) == 0) } catch (_: NotStored) {}
                    else -> world.copy(device, world.devices.random(random).takeIf { it !== device } ?: return@repeat)
                }
                note()
            }
            world.devices.forEach { if (it.failing) { it.kill(); it.failing = false } }
            note()
            try {
                world.assertSettled()
                if (vanish) return@repeat
                world.devices.forEach { device -> assertEquals(emptySet(), stored - device.allWords(), "${device.name} lost something") }
                val all = world.devices.map { device -> device.plain().mapValues { (_, note) -> Triple(note.words, note.title, note.folders) } }
                all.forEach { assertEquals(all[0], it) }
            } catch (error: Throwable) { throw AssertionError("seed $seed: ${error.message}", error) }
        }
        println("worlds=$WORLDS clones=$clones kills=$kills lostSaves=$lostSaves backs=$backs")
        assertTrue(listOf(clones, kills, lostSaves, backs).all { it > WORLDS / 10 })
    }

    /** Two devices with one id go on from the same high number: "one more" would be the same number for both. */
    @Test fun aNumberIsNeverGivenTwice() {
        val clock = SyncClock(mapOf("a" to SyncClock.after(1L shl 40)))
        val given = List(20) { clock.ticked("a", 5).counts.getValue("a") }
        assertTrue(given.all { it > clock.counts.getValue("a") })
        assertTrue(given.toSet().size > 15)
    }

    @Test fun aLibraryThatWentBackTakesTheNewerVersionAgain() {
        val world = World(); val a = world.device("a"); val b = world.device("b")
        a.create("n1"); world.settle()
        val word = a.write("n1"); a.sync(); world.copy(a, b)
        assertEquals(1, b.sync().taken)
        b.goBack()
        assertFalse(word in b.allWords())
        world.assertSettled()
        assertTrue(word in a.allWords() && word in b.allWords())
        assertEquals(1, a.notes.size)
    }

    @Test fun aChangeNothingVouchesForIsKeptBesideTheOther() {
        val world = World(); val a = world.device("a"); val b = world.device("b")
        a.create("n1"); world.settle()
        val word = a.write("n1"); world.settle()
        b.edit("n1") { it.copy(words = listOf("unknown"), changedAt = 1) }
        world.assertSettled()
        for (device in listOf(a, b)) { assertTrue(device.allWords().containsAll(listOf(word, "unknown"))); assertEquals(2, device.notes.size) }
    }

    @Test fun fileNames() {
        assertEquals("Note [a-1].folio", SyncNames.file("  ", "a-1"))
        assertEquals("(x) y [a-1].folio", SyncNames.file("[x] y", "a-1"))
        assertEquals("Note [a-1].folio", SyncNames.file("...", "a-1"))
        assertTrue(SyncNames.file("🙂".repeat(80), "a".repeat(36)).encodeToByteArray().size <= 150)
        for (title in listOf("a [b", "..syncthing.x", "~syncthing~x", "🙂".repeat(80), "a\nb", "दैनिक")) {
            val read = assertNotNull(SyncNames.read(SyncNames.file(title, "id-1")), title)
            assertEquals("id-1" to true, read.id to read.exact)
        }
        assertFalse(assertNotNull(SyncNames.read("Note [a-1].sync-conflict-20260101-120000-ABCDEFG.folio")).exact)
        assertFalse(assertNotNull(SyncNames.read("Note [a-1] (1).folio")).exact)
        for (name in listOf(".syncthing.Note [a-1].folio.tmp", "~syncthing~Note [a-1].folio.tmp", ".syncthing.Note [a-1].folio", "Note.folio", "Note [../x].folio", "Note [a-1].pdf", SyncNames.temporary()))
            assertNull(SyncNames.read(name), name)
        assertEquals(SyncNames.copyId("a", "b"), SyncNames.copyId("a", "b"))
        assertTrue(SyncNames.isUsable(SyncNames.copyId("a", "b")))
    }

    @Test fun aHeaderFromOutsideIsChecked() {
        val header = SyncHeader("a-1", SyncVersion(SyncState("b", "m"), SyncClock(mapOf("d" to 3))), SyncPlace("T", listOf("F", "G"), true, 5))
        fun read(text: String) = SyncJson.readHeader(NotebookJsonReader().metadata(text))
        val text = SyncJson.header(header)
        assertEquals(header, read(text))
        assertEquals(SyncProblem.Newer, runCatching { read(text.replace("\"version\":1", "\"version\":2")) }.exceptionOrNull().let { (it as SyncFileProblem).problem })
        for ((from, to) in listOf("a-1" to "../x", "\"d\":3" to "\"d\":-3", "\"d\":3" to "\"d\":9000000000000000000", "\"clock\"" to "\"clocks\""))
            assertTrue(runCatching { read(text.replace(from, to)) }.isFailure, to)
        assertEquals(listOf("F x"), read(text.replace("[\"F\",\"G\"]", "[\"F\\nx\",\"\"]")).place.folders)
    }
}
