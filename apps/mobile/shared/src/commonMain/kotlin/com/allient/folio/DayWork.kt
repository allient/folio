package com.allient.folio

/** Page [pageId] of a note was worked on without a long pause, last at [at] and first at [from] (milliseconds since 1970). */
data class NoteEdit(val noteId: String, val pageId: String, val at: Long, val from: Long = at)

/** Some time spent on something, in milliseconds since 1970. */
data class Stretch(val from: Long, val to: Long) {
    companion object {
        /** A pause as long as this ends a stretch of work. */
        const val PAUSE = 15 * 60_000L

        /** [all] in order, those with less than [PAUSE] between them as one. */
        fun joined(all: List<Stretch>): List<Stretch> = ArrayList<Stretch>().apply {
            for (next in all.sortedBy { it.from }) {
                val last = lastOrNull()
                if (last != null && next.from - last.to < PAUSE) this[lastIndex] = last.copy(to = maxOf(last.to, next.to)) else add(next)
            }
        }
    }
}

/** A page worked on: which one of its note ([number], from 1). */
data class WorkedPage(val pageId: String, val number: Int)

/**
 * A note worked on during a day: its [pages] of that day that still exist, in their order, the one it was left on ([pageId])
 * and when. No pages: only the note's own dates are known. [made]: the note is from that day.
 */
data class DayNote(val noteId: String, val pageId: String, val title: String, val at: Long, val pages: List<WorkedPage> = emptyList(), val made: Boolean = false,
    /** When it was worked on, as far as it is known. */
    val times: List<Stretch> = listOf(Stretch(at, at)))

/** A book read during a day: for how long and until when. */
data class DayBook(val bookId: String, val title: String, val at: Long, val millis: Long, val times: List<Stretch> = listOf(Stretch(at - millis, at)))

/** What was worked on each day, for the calendar. The days are the device's, so [dayOf] is asked for them. */
object DayWork {
    /**
     * The pages that [after] has written differently from [before]. Runs on every stroke, so it compares by reference: an
     * edited page is a new object, and so is each list in it that changed. Moving, naming or opening a note is not work on
     * it, and a note that was not there (an import, a restored backup) says itself when it was made and changed.
     * A note knows only its last change, so the first edit of a day also hands on the one it replaces, with no page.
     */
    fun edits(before: List<Notebook>, after: List<Notebook>, dayOf: (Long) -> Int): List<NoteEdit> {
        if (before === after) return emptyList()
        var old: Map<String, Notebook>? = null
        return after.flatMapIndexed { index, note ->
            // Almost always in the same place; the map is only made when it is not.
            val was = before.getOrNull(index)?.takeIf { it.id == note.id } ?: (old ?: before.associateBy { it.id }.also { old = it })[note.id]
            if (was == null || was === note || note.calendar > 0 || note.updatedAt <= was.updatedAt || was.pages === note.pages) return@flatMapIndexed emptyList()
            val pages = was.pages.associateBy { it.id }
            note.pages.filter { page -> pages[page.id].let { it !== page && (it == null || differs(it, page)) } }.map { NoteEdit(note.id, it.id, note.updatedAt) }
                .let { edits -> if (edits.isEmpty() || was.updatedAt <= 0 || dayOf(was.updatedAt) == dayOf(note.updatedAt)) edits else listOf(NoteEdit(note.id, "", was.updatedAt)) + edits }
        }
    }

    private fun differs(a: NotebookPage, b: NotebookPage) =
        a.strokes !== b.strokes || a.texts !== b.texts || a.images !== b.images || a.blocks !== b.blocks || a.template != b.template || a.paperColor != b.paperColor

    /**
     * The notes of each day, the last one first. [logged] is what was noted while writing. The day a note was made and the
     * day of its last change come from the note itself, so notes from before Folio kept this, or from another device, show too.
     */
    fun notes(logged: List<NoteEdit>, notebooks: List<Notebook>, dayOf: (Long) -> Int): Map<Int, List<DayNote>> {
        val shown = notebooks.filter { it.deletedAt == 0L && it.calendar == 0 }.associateBy { it.id }
        val days = HashMap<Int, HashMap<String, DayNote>>()
        for ((day, edits) in logged.groupBy { dayOf(it.at) }) for ((id, pages) in edits.groupBy { it.noteId }) {
            val note = shown[id] ?: continue
            val there = pages.mapTo(HashSet()) { it.pageId }
            val worked = note.pages.mapIndexedNotNull { index, page -> if (page.id in there) WorkedPage(page.id, index + 1) else null }
            val last = pages.maxBy { it.at }
            val open = pages.filter { edit -> worked.any { it.pageId == edit.pageId } }.maxByOrNull { it.at }?.pageId
                ?: (note.pages.firstOrNull { it.id == note.lastViewedPageId } ?: note.pages.firstOrNull())?.id ?: continue
            days.getOrPut(day) { HashMap() }[id] = DayNote(id, open, note.title, last.at, worked, times = Stretch.joined(pages.map { Stretch(it.from, it.at) }))
        }
        for (note in shown.values) {
            val page = note.pages.firstOrNull { it.id == note.lastViewedPageId } ?: note.pages.firstOrNull() ?: continue
            for (at in listOf(note.updatedAt, note.createdAt)) if (at > 0) days.getOrPut(dayOf(at)) { HashMap() }.getOrPut(note.id) { DayNote(note.id, page.id, note.title, at) }
            if (note.createdAt > 0) days.getValue(dayOf(note.createdAt)).let { it[note.id] = it.getValue(note.id).copy(made = true) }
        }
        return days.mapValues { (_, notes) -> notes.values.sortedWith(compareByDescending<DayNote> { it.at }.thenBy { it.noteId }) }
    }
}
