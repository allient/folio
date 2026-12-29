package com.allient.folio.home

/** A line of the library's list: [item] with how deep it lies; [holds] when it is a folder with something in it, [open] when that shows under it. */
data class TreeRow<T>(val item: T, val depth: Int, val holds: Boolean, val open: Boolean)

/** The lines of the list: [top], each open folder followed by what is [inside] it. [folder] names an item's folder, null when it is none. */
fun <T> treeRows(top: List<T>, open: Set<String>, folder: (T) -> String?, holds: (String) -> Boolean, inside: (String) -> List<T>): List<TreeRow<T>> {
    val rows = mutableListOf<TreeRow<T>>()
    val above = mutableSetOf<String>()
    fun add(items: List<T>, depth: Int) {
        items.forEach { item ->
            val id = folder(item)
            val full = id != null && holds(id)
            val shows = full && id in open && id !in above
            rows += TreeRow(item, depth, full, shows)
            if (shows && id != null) { above += id; add(inside(id), depth + 1); above -= id }
        }
    }
    add(top, 0)
    return rows
}

/**
 * The documents to move on their own when the folders [folderIds] move too: one that lies in a moved folder goes with it and
 * keeps its place. [placed] tells the folder of a document.
 */
fun List<NoteFolder>.movedAlone(folderIds: Set<String>, documents: Set<String>, placed: (String) -> String?): Set<String> {
    val moving = withSubfolders(folderIds)
    return documents.filterNot { placed(it) in moving }.toSet()
}
