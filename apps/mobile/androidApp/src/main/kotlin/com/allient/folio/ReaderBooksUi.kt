package com.allient.folio

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.allient.folio.reader.ReaderDocument

/** Another book without going back to the library: the one being read with its details, and the rest, the last ones read first. */
@Composable
internal fun ColumnScope.BooksPanel(books: List<ReaderDocument>, current: ReaderDocument?, pages: Int?, saving: Boolean, onOpen: (String) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    current?.let { book ->
        val format = book.format.uppercase()
        val details = if (pages != null) pluralStringResource(R.plurals.reader_document_pages, pages, format, pages) else stringResource(R.string.reader_document_epub, format)
        Text(stringResource(R.string.reader_books_reading), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        BookLine(book.title, "$details, " + stringResource(if (saving) R.string.reader_saving else R.string.reader_saved_on_device), Modifier.padding(bottom = 8.dp))
    }
    val others = books.filter { it.id != current?.id }.sortedByDescending { it.openedAt }
    if (others.isEmpty()) { Text(stringResource(R.string.reader_split_import_first), Modifier.padding(vertical = 20.dp)); return }
    if (others.size > 6) OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(bottom = 8.dp).testTag("reader-books-filter"), label = { Text(stringResource(R.string.reader_books_filter)) }, singleLine = true)
    val found = others.filter { book -> query.isBlank() || book.title.contains(query.trim(), true) || book.author.contains(query.trim(), true) }
    if (found.isEmpty()) Text(stringResource(R.string.reader_no_matches), Modifier.padding(vertical = 20.dp))
    LazyColumn(Modifier.weight(1f, fill = false)) {
        items(found, key = { it.id }) { book ->
            HorizontalDivider()
            BookLine(book.title, listOfNotNull(book.author.ifBlank { null }, book.format.uppercase(), readerPercent(book.progress).takeIf { book.openedAt > 0 }).joinToString(", "),
                Modifier.clickable { onOpen(book.id) }.testTag("reader-book-choice-${book.id}"))
        }
    }
}

@Composable
private fun BookLine(title: String, details: String, modifier: Modifier) =
    Column(modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 10.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.Start) {
        Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(details, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
