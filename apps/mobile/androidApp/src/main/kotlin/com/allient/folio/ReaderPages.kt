package com.allient.folio

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.allient.folio.reader.AnnotationKind
import com.allient.folio.reader.ReaderAnnotation

/** Every page of the book in small, open at the one being read. [query] is the start of a page number. */
@Composable
internal fun PagesGrid(session: PdfReaderSession, page: Int, marks: List<ReaderAnnotation>, query: String, reversed: Boolean, modifier: Modifier = Modifier, onOpen: (Int) -> Unit) {
    val wanted = query.trim()
    val pages = remember(session, wanted, reversed) {
        (0 until session.pageCount).filter { wanted.isEmpty() || "${it + 1}".startsWith(wanted) }.let { if (reversed) it.asReversed() else it }
    }
    val ink = remember(marks) { marks.filter { it.kind == AnnotationKind.INK }.groupBy { it.page } }
    if (pages.isEmpty()) { Box(modifier.fillMaxWidth()) { Text(stringResource(R.string.reader_no_matches), Modifier.padding(24.dp), fontSize = 14.sp) }; return }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val columns = (maxWidth / 130.dp).toInt().coerceIn(2, 8)
        // The page being read opens in sight, with the row before it above.
        val grid = remember(pages, columns) { androidx.compose.foundation.lazy.grid.LazyGridState((pages.indexOf(page).coerceAtLeast(0) - columns).coerceAtLeast(0)) }
        val handle = remember { FastScrollState() }
        Box(Modifier.fillMaxSize().fastScrollDrag(handle)) {
            LazyVerticalGrid(GridCells.Fixed(columns), Modifier.fillMaxSize().testTag("reader-pages-grid"), grid, PaddingValues(start = 16.dp, top = 12.dp, end = 32.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(pages, key = { it }) { index ->
                    val strokes = ink[index].orEmpty()
                    PageCell(session, index, strokes.map { it.anchor }, strokes.map { it.color }, index == page, Modifier, "reader-page-$index", { onOpen(index) })
                }
            }
            FastScrollHandle(handle, grid)
        }
    }
}
