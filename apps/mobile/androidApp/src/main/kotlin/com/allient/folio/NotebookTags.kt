package com.allient.folio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.IdentityHashMap

/** The tags on the writing of a notebook, page by page. A page is read again only when it changed: a notebook can hold 100,000 strokes. */
internal class WritingTags {
    private var read = IdentityHashMap<NotebookPage, Set<String>>()

    /** Each tag on the writing with the pages that have it, in page order. */
    fun of(pages: List<NotebookPage>): Map<String, List<NotebookPage>> {
        val next = IdentityHashMap<NotebookPage, Set<String>>(pages.size)
        val tags = LinkedHashMap<String, MutableList<NotebookPage>>()
        for (page in pages) {
            val here = read[page] ?: buildSet { for (stroke in page.strokes) if (stroke.tags.isNotEmpty()) addAll(stroke.tags) }
            next[page] = here
            for (tag in here) tags.getOrPut(tag) { mutableListOf() } += page
        }
        read = next
        return tags
    }
}

/** This page with [tag] taken off all its writing. */
internal fun NotebookPage.untagged(tag: String): NotebookPage =
    if (strokes.none { tag in it.tags }) this else copy(strokes = strokes.map { if (tag in it.tags) it.copy(tags = it.tags - tag) else it })

/** What is typed as a tag, without the # and the spaces around it. */
internal fun tagTyped(text: String): String = text.trim().trimStart('#').trim()

/**
 * The tags of a notebook, or of the [selected] strokes: what is there first, then a field to add one, and the tags of the
 * other notes to add with a tap. It stays open, so what was added is seen at once.
 */
@Composable
internal fun NotebookTags(
    notebook: Notebook, writing: Map<String, List<NotebookPage>>, others: List<Notebook>, /** The tags of the chosen writing, or null for the whole notebook. */ selected: List<String>?, strokes: Int,
    onAdd: (String) -> Unit, onRemove: (String) -> Unit, onRemoveFromWriting: (String) -> Unit, onPage: (Int) -> Unit,
) {
    var draft by rememberSaveable { mutableStateOf("") }
    val here = selected ?: notebook.tags
    fun add(text: String) { val tag = tagTyped(text); if (tag.isNotEmpty() && here.none { it.equals(tag, true) }) onAdd(tag); draft = "" }
    val known = remember(others, notebook.tags) {
        (notebook.tags + others.filter { it.deletedAt == 0L }.flatMap { it.tags }).groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }.distinctBy { it.lowercase() }
    }
    val offered = known.filter { tag -> here.none { it.equals(tag, true) } }.take(12)
    Text(if (selected == null) stringResource(R.string.editor_tags_for_notebook) else pluralStringResource(R.plurals.editor_tag_selected_strokes, strokes, strokes), fontSize = 14.sp, lineHeight = 19.sp, color = ChromeMuted)
    if (here.isNotEmpty()) FlowRow(Modifier.testTag("tags-here"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        here.forEach { tag ->
            val remove = stringResource(R.string.editor_remove_tag, tag)
            Row(Modifier.padding(vertical = 4.dp).height(40.dp).background(FolioBrand.SageSoft, RoundedCornerShape(12.dp)).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("#$tag", Modifier.widthIn(max = 220.dp), fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, color = ChromeInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(Modifier.size(44.dp, 40.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { onRemove(tag) }.testTag("tag-remove-$tag").semantics { contentDescription = remove }, contentAlignment = Alignment.Center) { InkSymbol(InkIcon.Close, Modifier.size(16.dp)) }
            }
        }
    }
    if (selected == null && writing.isNotEmpty()) {
        Text(stringResource(R.string.editor_tags_writing), Modifier.padding(top = 6.dp), fontSize = 14.sp, lineHeight = 19.sp, color = ChromeMuted)
        Column {
            writing.forEach { (tag, pages) ->
                val first = notebook.pages.indexOfFirst { it.id == pages.first().id }
                val remove = stringResource(R.string.editor_remove_tag, tag)
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { if (first >= 0) onPage(first) }.heightIn(min = 52.dp).testTag("tag-writing-$tag"), verticalAlignment = Alignment.CenterVertically) {
                    Text("#$tag", Modifier.weight(1f).padding(horizontal = 4.dp), fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, color = ChromeInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!notebook.infiniteCanvas) Text(if (pages.size == 1) stringResource(R.string.panel_page_number, first + 1) else pluralStringResource(R.plurals.panel_tag_pages, pages.size, pages.size), fontSize = 14.sp, color = ChromeMuted)
                    Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { onRemoveFromWriting(tag) }.semantics { contentDescription = remove }, contentAlignment = Alignment.Center) { InkSymbol(InkIcon.Close, Modifier.size(16.dp)) }
                }
            }
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(draft, { draft = it }, Modifier.weight(1f).testTag("text-field-tags"), label = { Text(stringResource(R.string.editor_field_tag)) }, singleLine = true, shape = RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { add(draft) }))
        Button({ add(draft) }, Modifier.padding(top = 8.dp).height(52.dp).testTag("tag-add"), enabled = tagTyped(draft).isNotEmpty(), shape = RoundedCornerShape(14.dp)) { Text(stringResource(R.string.editor_add_tag)) }
    }
    if (offered.isNotEmpty()) {
        Text(stringResource(R.string.editor_tags_known), Modifier.padding(top = 6.dp), fontSize = 14.sp, lineHeight = 19.sp, color = ChromeMuted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            offered.forEach { tag ->
                Box(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button) { add(tag) }.testTag("tag-offer-$tag"), contentAlignment = Alignment.Center) {
                    Text("+ $tag", Modifier.border(1.dp, ChromeLine, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 8.dp), fontSize = 15.sp, lineHeight = 20.sp, color = ChromeInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** The notebook's tags in its first bar: the first by name and how many more there are. Nothing without tags. */
@Composable
internal fun TagSign(tags: List<String>, max: Dp, onClick: () -> Unit) {
    if (tags.isEmpty()) return
    val label = stringResource(R.string.editor_sheet_tags) + ": " + tags.joinToString(", ")
    Box(Modifier.height(48.dp).widthIn(max = max).clickable(role = Role.Button, onClick = onClick).testTag("note-tags").semantics { contentDescription = label }.padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
        Row(Modifier.background(FolioBrand.SageSoft, RoundedCornerShape(9.dp)).padding(horizontal = 9.dp, vertical = 4.dp)) {
            Text("#" + tags.first(), Modifier.weight(1f, fill = false), fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, color = ChromeInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (tags.size > 1) Text(" +${tags.size - 1}", fontSize = 13.sp, lineHeight = 18.sp, color = ChromeInk, maxLines = 1)
        }
    }
}
