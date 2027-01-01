package com.allient.folio

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Search inside a notebook: typed text, outlines, tags and, with **Preferences → Search handwriting** on, what the
 * handwriting says (issue #42). Pages the library has not read yet are read while the panel is open.
 */
@Composable
internal fun NotebookSearchPanel(notebook: Notebook, query: String, onQuery: (String) -> Unit, onOpenPage: (Int) -> Unit) {
    val context = LocalContext.current
    val searchHandwriting = remember { HomePreferencesStore(context).read().searchHandwriting }
    var ink by remember(notebook.id) { mutableStateOf(emptyMap<String, String>()) }
    var reading by remember { mutableStateOf(searchHandwriting) }
    var failed by remember { mutableStateOf(false) }
    if (searchHandwriting) LaunchedEffect(notebook.id, notebook.pages) {
        reading = true
        var failure: Throwable? = null
        val language = HandwritingRecognizer.language(context)
        InkSearchIndex.of(context).updateNotebook(notebook, language,
            read = { HandwritingRecognizer.recognizeLines(it, language).firstOrNull().orEmpty() },
            onFailure = { if (failure == null) failure = it },
        ) { withContext(Dispatchers.Main) { ink = it } }
        failure?.let { AppAnalytics.recordDownload(it, "ink_search") }
        failed = failure != null
        reading = false
    }
    OutlinedTextField(query, onQuery, label = { Text(stringResource(R.string.editor_search_hint)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
    val results = if (query.isBlank()) emptyList() else notebook.pages.withIndex().filter { (_, page) ->
        matchesSearch(query, page.outline, page.texts.joinToString(" ") { it.text }, page.blocks.joinToString("\n") { it.text }, page.strokes.flatMap { it.tags }.joinToString(" "), ink[page.id].orEmpty())
    }
    results.forEach { (index, page) ->
        ToolAction(InkIcon.Pages, stringResource(R.string.editor_page_number, index + 1),
            page.outline.ifBlank { null } ?: ink[page.id]?.let { matchExcerpt(it, query) }) { onOpenPage(index) }
    }
    @Composable fun note(text: Int) = Text(stringResource(text), fontSize = 11.sp, color = ChromeMuted)
    when {
        reading && query.isNotBlank() -> note(R.string.editor_search_reading)
        query.isNotBlank() && results.isEmpty() -> note(R.string.editor_search_no_matches)
        query.isBlank() -> note(if (searchHandwriting) R.string.editor_search_help_handwriting else R.string.editor_search_help)
    }
    if (!searchHandwriting) note(R.string.editor_search_handwriting_off)
    else if (failed && !reading) note(R.string.editor_search_handwriting_failed)
}

/** The words around the first match of [query] in [text], or null when it is not there. */
internal fun matchExcerpt(text: String, query: String, around: Int = 30): String? {
    val needle = query.trim()
    val at = text.indexOf(needle, ignoreCase = true).takeIf { it >= 0 && needle.isNotEmpty() } ?: return null
    val start = (at - around).coerceAtLeast(0)
    val end = (at + needle.length + around).coerceAtMost(text.length)
    return (if (start > 0) "…" else "") + text.substring(start, end).trim() + if (end < text.length) "…" else ""
}
