package com.allient.folio

/** The notebook with [pageId] at position [to] (clamped) and every other page in its order; unchanged if nothing moves. */
internal fun Notebook.withPageMoved(pageId: String, to: Int): Notebook {
    val from = pages.indexOfFirst { it.id == pageId }
    val target = to.coerceIn(0, pages.lastIndex)
    if (from < 0 || from == target) return this
    return copy(pages = pages.toMutableList().apply { add(target, removeAt(from)) })
}

/** The notebook with [page] inserted at position [at] (clamped). */
internal fun Notebook.withPageInserted(at: Int, page: NotebookPage): Notebook =
    copy(pages = pages.toMutableList().apply { add(at.coerceIn(0, size), page) })
