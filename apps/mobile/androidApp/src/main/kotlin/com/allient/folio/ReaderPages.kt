package com.allient.folio

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.allient.folio.reader.AnnotationKind
import com.allient.folio.reader.ReaderAnnotation
import com.allient.folio.reader.ReadingOrder

/**
 * Every page of the book in small, in the person's order and open at the one being read. [query] is the start of a page
 * number. A page held and dragged changes its place ([onOrder]); the file stays as it is.
 */
@Composable
internal fun PagesGrid(session: PdfReaderSession, page: Int, marks: List<ReaderAnnotation>, query: String, reversed: Boolean, modifier: Modifier = Modifier, onOrder: (ReadingOrder) -> Unit, onOpen: (Int) -> Unit) {
    val wanted = query.trim()
    val order = session.order
    val pages = remember(session, order, wanted, reversed) {
        (0 until session.pageCount).filter { wanted.isEmpty() || "${it + 1}".startsWith(wanted) }.map(order::at).let { if (reversed) it.asReversed() else it }
    }
    val ink = remember(marks) { marks.filter { it.kind == AnnotationKind.INK }.groupBy { it.page } }
    if (pages.isEmpty()) { Box(modifier.fillMaxWidth()) { Text(stringResource(R.string.reader_no_matches), Modifier.padding(24.dp), fontSize = 14.sp) }; return }
    // Among a few pages found by their number there is no place to drag to.
    val movable = wanted.isEmpty() && session.pageCount > 1
    val reorder = remember(session) { PageReorderState() }
    fun place(at: Int) = if (reversed) session.pageCount - 1 - at else at
    val earlier = stringResource(R.string.panel_move_earlier); val later = stringResource(R.string.panel_move_later)
    Column(modifier.fillMaxWidth()) {
        if (movable) PagesOrderRow(session, onOrder)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val columns = (maxWidth / 130.dp).toInt().coerceIn(2, 8)
            // The page being read opens in sight, with the row before it above. A page moved leaves the grid where it is.
            val grid = remember(session, wanted, reversed, columns) { LazyGridState((pages.indexOf(page).coerceAtLeast(0) - columns).coerceAtLeast(0)) }
            val handle = remember { FastScrollState() }
            val shown = if (reorder.dragged == null) pages else reorder.preview.map(String::toInt)
            Box(Modifier.fillMaxSize().fastScrollDrag(handle)) {
                LazyVerticalGrid(GridCells.Fixed(columns), Modifier.fillMaxSize().testTag("reader-pages-grid").then(if (movable) Modifier.pageReorder(reorder, pages.map(Int::toString), grid,
                    { grid.requestScrollToItem(grid.firstVisibleItemIndex, grid.firstVisibleItemScrollOffset) }, { id, to -> session.order.let { if (it.of(id.toInt()) != place(to)) onOrder(it.moved(id.toInt(), place(to))) } }, hold = true) else Modifier),
                    grid, PaddingValues(horizontal = 24.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(shown, key = { it }) { index ->
                        val strokes = ink[index].orEmpty()
                        ReorderablePage(reorder, "$index") {
                            PageCell(session, index, strokes.map { it.anchor }, strokes.map { it.color }, index == page, if (!movable) Modifier else Modifier.semantics {
                                // Dragging is no way for a screen reader, so the same is among its actions.
                                fun by(steps: Int): Boolean { val at = session.order.of(index) + steps; if (at !in 0 until session.pageCount) return false; onOrder(session.order.moved(index, at)); return true }
                                customActions = listOf(CustomAccessibilityAction(earlier) { by(-1) }, CustomAccessibilityAction(later) { by(1) })
                            }, "reader-page-$index", { onOpen(index) })
                        }
                    }
                }
                FastScrollHandle(handle, grid)
            }
        }
    }
}

/** Says how to move a page and, once one was moved, leads back to the order of the file; that can be undone while the grid is open. */
@Composable
private fun PagesOrderRow(session: PdfReaderSession, onOrder: (ReadingOrder) -> Unit) {
    val order = session.order
    var given by remember(session) { mutableStateOf<ReadingOrder?>(null) }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.reader_pages_hold), Modifier.weight(1f), fontSize = 13.sp, color = ChromeMuted)
        if (order.changed) TextButton({ given = order; onOrder(ReadingOrder(session.pageCount)) }, Modifier.testTag("reader-pages-original")) { Text(stringResource(R.string.reader_pages_original)) }
        else given?.let { before -> TextButton({ given = null; onOrder(before) }, Modifier.testTag("reader-pages-undo")) { Text(stringResource(R.string.reader_undo)) } }
    }
}
