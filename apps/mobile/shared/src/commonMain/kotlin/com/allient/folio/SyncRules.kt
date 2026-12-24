package com.allient.folio

/**
 * One version of a notebook or folder in the sync folder. [rev] names it: it is made from the content and every version
 * before it, so the same content made in another way is another version. [history] holds the versions it was made from, oldest first. [content] tells equal
 * content apart from changed content. A [gone] version says the item was deleted for good.
 */
data class SyncVersion(
    val rev: String, val history: List<String> = emptyList(), val content: String = "", val updatedAt: Long = 0,
    val trashed: Boolean = false, val gone: Boolean = false,
) {
    fun descendsFrom(other: SyncVersion) = other.rev in history

    /**
     * The version that settles this one and [other], made on both sides, with this one's content. It descends from both, so
     * every device follows it; remembering the choice only here would let two devices each believe that theirs won.
     */
    fun merging(other: SyncVersion, digest: (String) -> String): SyncVersion =
        next((other.history + other.rev + history + rev).asReversed().distinct().asReversed(), content, updatedAt, trashed, gone, digest)

    companion object {
        /** A device this many versions behind is treated as having changes of its own: both are kept. */
        const val LONGEST_HISTORY = 100

        /** The version that follows [base] (null: the first one). [digest] turns a text into a name of 16 hex digits. */
        fun after(base: SyncVersion?, content: String, updatedAt: Long, trashed: Boolean, gone: Boolean, digest: (String) -> String): SyncVersion =
            next(base?.let { it.history + it.rev }.orEmpty(), content, updatedAt, trashed, gone, digest)

        private fun next(before: List<String>, content: String, updatedAt: Long, trashed: Boolean, gone: Boolean, digest: (String) -> String): SyncVersion {
            val history = before.takeLast(LONGEST_HISTORY)
            return SyncVersion(digest("$gone\n$content\n" + history.sorted().joinToString(" ")), history, content, updatedAt, trashed, gone)
        }
    }
}

/** What to do about one item. */
sealed interface SyncStep {
    data object InStep : SyncStep
    /** Ours is newer, or the folder does not have it yet. */
    data object Upload : SyncStep
    /** Newer than ours: it takes its place (a gone one moves ours to Trash). */
    data class Take(val version: SyncVersion) : SyncStep
    /** Made on both sides. Ours stays or gives way, and what gives way becomes a copy when [copy] is set (else nothing in it is lost). */
    data class Merge(val version: SyncVersion, val oursStays: Boolean, val copy: Boolean) : SyncStep
}

/**
 * Decides what syncing does, from the versions alone. Every device reaches the same result whatever order the files
 * arrive in, and nothing here ever erases a note: a deletion elsewhere is a move to Trash, and only of an unchanged note.
 */
object SyncRules {
    /** Notes in use before those in Trash, then the later change; the name decides a tie, so that all devices agree. */
    val order: Comparator<SyncVersion> = compareBy<SyncVersion>({ !it.gone }, { !it.trashed }, { it.updatedAt }).thenBy { it.rev }

    /** The versions no other one was made from. */
    fun heads(versions: List<SyncVersion>) = versions.filter { version -> versions.none { it.rev != version.rev && it.descendsFrom(version) } }

    /** [mine] is null when this device does not have the item and did not delete it. */
    fun step(mine: SyncVersion?, folder: List<SyncVersion>): SyncStep {
        val heads = heads(folder)
        if (mine == null) return heads.maxWithOrNull(order)?.takeIf { !it.gone }?.let(SyncStep::Take) ?: SyncStep.InStep
        val present = folder.any { it.rev == mine.rev }
        val others = heads.filter { it.rev != mine.rev && it.rev !in mine.history }
        others.filter { it.descendsFrom(mine) }.maxWithOrNull(order)?.let { return SyncStep.Take(it) }
        val other = others.maxWithOrNull(order) ?: return if (present) SyncStep.InStep else SyncStep.Upload
        return when {
            // A note in use beats a deletion; whoever has the note settles it.
            mine.gone && !other.gone -> SyncStep.Take(other)
            other.gone || mine.content == other.content -> SyncStep.Merge(other, oursStays = true, copy = false)
            else -> SyncStep.Merge(other, oursStays = order.compare(mine, other) > 0, copy = true)
        }
    }

    /** The files that [mine] replaces, once it is in the folder itself. */
    fun outdated(mine: SyncVersion, folder: List<String>): List<String> = if (mine.rev !in folder) emptyList() else folder.filter { it in mine.history }
}

/** The files of a sync folder: `n-<id>.<rev>.folio` (a notebook), `f-<id>.<rev>.json` (a folder), `….gone.json` (deleted for good). */
data class SyncName(val kind: Char, val id: String, val rev: String, val gone: Boolean = false) {
    val file: String get() = "$kind-$id.$rev" + when { gone -> ".gone.json"; kind == NOTE -> ".folio"; else -> ".json" }

    companion object {
        const val NOTE = 'n'; const val FOLDER = 'f'
        /** Says that a folder is one of these, and how it is locked. */
        const val MARKER = "folio-sync.json"
        private val pattern = Regex("""^([nf])-([A-Za-z0-9_-]{1,80})\.([0-9a-f]{16})(\.gone\.json|\.folio|\.json)$""")
        private val id = Regex("[A-Za-z0-9_-]{1,80}")

        fun canName(value: String) = id.matches(value)

        /** Null for every file that is not one of these; those are never read, changed or deleted. */
        fun of(file: String): SyncName? = pattern.matchEntire(file)?.destructured?.let { (kind, id, rev, end) ->
            SyncName(kind[0], id, rev, end == ".gone.json").takeIf { it.file == file }
        }
    }
}
