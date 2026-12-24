package com.allient.folio

import kotlin.random.Random
import kotlin.test.*

class SyncRulesTest {
    private fun version(rev: String, vararg history: String, content: String = rev, at: Long = 0, trashed: Boolean = false, gone: Boolean = false) =
        SyncVersion(rev, history.toList(), content, at, trashed, gone)

    @Test fun whatIsNewerWins() {
        val old = version("1"); val new = version("2", "1")
        assertEquals(SyncStep.Upload, SyncRules.step(old, emptyList()))
        assertEquals(SyncStep.Upload, SyncRules.step(new, listOf(old)))
        assertEquals(SyncStep.InStep, SyncRules.step(new, listOf(new, old)))
        assertEquals(SyncStep.Take(new), SyncRules.step(old, listOf(new)))
        // The old file has not disappeared yet: still the same answer.
        assertEquals(SyncStep.Take(new), SyncRules.step(old, listOf(old, new)))
        assertEquals(SyncStep.Take(new), SyncRules.step(null, listOf(old, new)))
        assertEquals(SyncStep.InStep, SyncRules.step(null, emptyList()))
    }

    @Test fun changesOnBothSidesAreKept() {
        val a = version("a", "1", at = 5); val b = version("b", "1", at = 9)
        assertEquals(SyncStep.Merge(b, oursStays = false, copy = true), SyncRules.step(a, listOf(b)))
        assertEquals(SyncStep.Merge(a, oursStays = true, copy = true), SyncRules.step(b, listOf(a)))
        // The one in Trash gives way, whatever its time.
        assertEquals(SyncStep.Merge(b.copy(trashed = true), oursStays = true, copy = true), SyncRules.step(a, listOf(b.copy(trashed = true))))
        // The same content on both sides makes no copy.
        val twin = b.copy(content = a.content)
        assertEquals(SyncStep.Merge(twin, oursStays = true, copy = false), SyncRules.step(a, listOf(twin)))
        // What settles it is newer than both, and the same on every device.
        val settled = b.merging(a, ::named)
        assertEquals("b", settled.content); assertTrue(settled.descendsFrom(a) && settled.descendsFrom(b))
        assertEquals(SyncStep.Take(settled), SyncRules.step(a, listOf(b, settled)))
    }

    @Test fun aDeletionNeverBeatsAChange() {
        val gone = version("x", "1", gone = true); val base = version("1"); val changed = version("2", "1", at = 3)
        assertEquals(SyncStep.Take(gone), SyncRules.step(base, listOf(gone)))
        assertEquals(SyncStep.Merge(gone, oursStays = true, copy = false), SyncRules.step(changed, listOf(gone)))
        assertEquals(SyncStep.Take(changed), SyncRules.step(gone, listOf(changed)))
        assertEquals(SyncStep.InStep, SyncRules.step(null, listOf(gone)))
    }

    @Test fun onlyReplacedFilesAreRemoved() {
        val mine = version("3", "1", "2")
        assertEquals(listOf("1", "2"), SyncRules.outdated(mine, listOf("1", "2", "3", "9")))
        assertEquals(emptyList(), SyncRules.outdated(mine, listOf("1", "2")), "Not before ours is there")
    }

    @Test fun onlyItsOwnFileNamesAreRead() {
        val names = listOf(SyncName('n', "3f1c-a", "0123456789abcdef"), SyncName('f', "work", "0123456789abcdef"), SyncName('n', "a", "0123456789abcdef", gone = true))
        names.forEach { assertEquals(it, SyncName.of(it.file)) }
        listOf("n-a.0123456789abcdef.folio.partial", "n-a.0123456789abcdef.json", "n-a b.0123456789abcdef.folio", "n-../a.0123456789abcdef.folio", "Folio-Backup-20261225-100000.folio",
            "n-a.0123456789abcdef (1).folio", SyncName.MARKER, "notes.txt").forEach { assertNull(SyncName.of(it), it) }
    }

    /** Devices that edit, trash, purge and sync in any order, through a folder whose files arrive late, end up the same and lose no text. */
    @Test fun devicesAlwaysAgreeInTheEnd() {
        repeat(3000) { seed -> simulate(Random(seed)) }
    }

    private class Device(val name: String) {
        /** Item to its text ("" when gone), and the version last in step. */
        val items = mutableMapOf<String, String>()
        val known = mutableMapOf<String, SyncVersion>()
        val purged = mutableSetOf<String>()
    }

    /** Short names instead of hashes: the same text always gets the same one. */
    private val names = mutableMapOf<String, String>()
    private fun named(text: String) = names.getOrPut(text) { "r${names.size}" }

    private fun simulate(random: Random) {
        val folder = mutableMapOf<Pair<String, String>, Pair<SyncVersion, String>>()
        val devices = List(3) { Device("d$it") }
        var clock = 0L
        /** When each text was written: the same on every device, as a note's own time is. */
        val written = mutableSetOf<String>(); val removed = mutableSetOf<String>()
        val times = mutableMapOf<String, Long>()

        fun sync(device: Device, hidden: Set<Pair<String, String>>) {
            repeat(4) {
                (device.items.keys + device.purged + folder.keys.map { it.first }).toList().forEach { id ->
                    repeat(6) steps@{
                        val base = device.known[id]; val text = device.items[id]
                        val mine = when {
                            text != null && base != null && !base.gone && base.content == text -> base
                            text != null -> SyncVersion.after(base, text, times[text] ?: 0, trashed = false, gone = false, ::named)
                            id in device.purged -> if (base?.gone == true) base else SyncVersion.after(base, "", 0, trashed = false, gone = true, ::named)
                            else -> null
                        }
                        val seen = folder.filterKeys { it.first == id && it !in hidden }.values.map { it.first }
                        when (val step = SyncRules.step(mine, seen)) {
                            SyncStep.InStep -> { mine?.let { device.known[id] = it; SyncRules.outdated(it, seen.map { file -> file.rev }).forEach { rev -> folder.remove(id to rev) } }; return@steps }
                            SyncStep.Upload -> { device.known[id] = mine!!; folder[id to mine.rev] = mine to text.orEmpty() }
                            is SyncStep.Take -> {
                                // The simulation has no Trash: a deletion elsewhere removes an unchanged item.
                                if (step.version.gone) { device.items.remove(id); device.purged += id } else { device.items[id] = step.version.content; device.purged -= id }
                                device.known[id] = step.version
                            }
                            is SyncStep.Merge -> {
                                val loser = if (step.oursStays) step.version else mine!!; val winner = if (step.oursStays) mine!! else step.version
                                if (step.copy) { device.items["$id+${loser.content}"] = loser.content; device.items[id] = winner.content }
                                device.known[id] = winner.merging(loser, ::named)
                                written += loser.content.takeIf { step.copy }.orEmpty()
                            }
                        }
                    }
                }
            }
        }

        repeat(25) {
            val device = devices[random.nextInt(3)]; clock++
            when (random.nextInt(6)) {
                0, 1 -> { val text = "t$clock"; device.items[listOf("p", "q")[random.nextInt(2)].also { device.purged -= it }] = text; times[text] = clock }
                2 -> device.items.keys.toList().randomOrNull(random)?.let { id -> removed += device.items.getValue(id); device.items.remove(id); device.purged += id }
                else -> sync(device, folder.keys.filter { random.nextInt(4) == 0 }.toSet())
            }
        }
        repeat(4) { devices.forEach { sync(it, emptySet()) } }
        assertEquals(devices[0].items, devices[1].items, "known " + devices.map { d -> d.known.toString() + " purged " + d.purged } + " folder " + folder.values.map { it.first }); assertEquals(devices[1].items, devices[2].items)
        assertEquals(devices[0].items.keys, folder.filterValues { !it.first.gone }.keys.map { it.first }.toSet())
        assertTrue(devices[0].items.values.containsAll(written - removed - ""), "Every text that gave way is in a copy")
        assertEquals(folder.size, folder.keys.map { it.first }.toSet().size, "One file for each item is left")
    }
}
