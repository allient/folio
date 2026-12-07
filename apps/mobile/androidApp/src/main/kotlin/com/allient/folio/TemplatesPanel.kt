package com.allient.folio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.allient.folio.home.AddOwnTemplateTile
import com.allient.folio.home.Choice
import com.allient.folio.home.DeleteOwnTemplateDialog
import com.allient.folio.home.FlatBar
import com.allient.folio.home.FlatSelect
import com.allient.folio.home.PaperSwatch
import com.allient.folio.home.paperColourChoices
import com.allient.folio.home.paperMenuId
import com.allient.folio.home.SheetTabs
import com.allient.folio.home.SheetTile
import com.allient.folio.home.TemplateGrid
import com.allient.folio.home.ownTemplateTiles

/**
 * The editor's Templates dialog, in the language of the New note sheet: a flat bar (paper colour, what it applies to),
 * the same tabs and the same centred grid. **Custom** lists every own template (the New note library, any orientation,
 * each tile in its own proportion) and starts the same Camera / Gallery / PDF flow. [onColour], [onBuiltIn] and [onOwn]
 * apply a choice to the current page or to all pages ([applyAll]); [onRemoveOwn] removes the own template picture.
 */
@Composable
internal fun ColumnScope.TemplatesPanel(
    page: NotebookPage, notebook: Notebook, tab: String, onTab: (String) -> Unit, recent: List<String>,
    own: OwnTemplatesFlow, applyAll: Boolean, onApplyAll: (Boolean) -> Unit,
    onColour: (String) -> Unit, onBuiltIn: (String) -> Unit, onOwn: (String) -> Unit, onRemoveOwn: () -> Unit,
) {
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    val aspect = notebook.widePageAspect ?: 0f
    val shape = pageHeightRatio(aspect)
    val tabs = listOf("Custom", "Recent", "General", "Learn", "Planner", "Write", "Work", "Art")
    val active = tab.takeIf { it in tabs } ?: "General"
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    deleting?.let { id -> DeleteOwnTemplateDialog(onConfirm = { own.api.onDelete(id); deleting = null }, onDismiss = { deleting = null }) }
    val colour = paperMenuId(page.paperColor)
    // Custom colours used lately are shared with the New note sheet; picking one here adds it to them.
    val context = androidx.compose.ui.platform.LocalContext.current
    val store = remember(context) { PaperColourStore(context) }
    var recents by remember { mutableStateOf(store.read().recents) }
    var picking by rememberSaveable { mutableStateOf(false) }
    if (picking) BrushColorPicker(PagePaper.argb(PagePaper.stored(page.paperColor)), { picking = false }, { argb ->
        picking = false
        val picked = PagePaper.fromArgb(argb)
        recents = store.pushRecent(picked).recents
        onColour(paperMenuId(picked))
    }, paper = true)
    FlatBar(flow = false) {
        FlatSelect("page-colour", stringResource(R.string.editor_page_colour), paperColourChoices(recents, colour), colour,
            { id -> if (id == "custom") picking = true else onColour(id) }, { PaperSwatch(colour) })
        FlatSelect("applies-to", stringResource(R.string.editor_applies_to), listOf(Choice("page", stringResource(R.string.editor_current_page)), Choice("all", stringResource(R.string.editor_all_pages))),
            if (applyAll) "all" else "page", { onApplyAll(it == "all") }, null)
    }
    Box(Modifier.padding(horizontal = 16.dp)) { SheetTabs(tabs.map { it to templateCategoryName(it) }, active, onTab, "template-tab") }
    Spacer(Modifier.size(10.dp))
    Box(Modifier.weight(1f).fillMaxWidth()) {
        TemplateGrid(wide) {
            if (active == "Custom") {
                val hasOwn = page.templatePictures().isNotEmpty() || (applyAll && notebook.pages.any { it.templatePictures().isNotEmpty() })
                if (hasOwn) item(span = { GridItemSpan(maxLineSpan) }, key = "remove-own") {
                    TextButton(onClick = onRemoveOwn, modifier = Modifier.heightIn(min = 48.dp).testTag("remove-own-template")) { Text(stringResource(R.string.editor_own_template_remove), fontSize = 14.sp) }
                }
                item(key = "custom-add") { AddOwnTemplateTile(shape) { source -> own.api.onAdd(source, NewNotePage.DEFAULT_SIZE, aspect > 0f) } }
                val current = page.templatePictures().map { it.path }
                ownTemplateTiles(own.items, own.items, { NewNotePage.shape(NewNotePage.DEFAULT_SIZE, it.landscape) }, { item -> current.any { CustomTemplates.isCopyOf(it, item.id) } },
                    { onOwn(it.id) }, { deleting = it }) { item ->
                    val itemAspect = NewNotePage.pageAspect(NewNotePage.DEFAULT_SIZE, item.landscape)
                    val preview = remember(item.id, page.paperColor) {
                        val file = own.templates.find(item.id)
                        runCatching { NotebookPage(paperColor = page.paperColor).withTemplatePicture(own.templates.fit(file!!, itemAspect)) }.getOrElse { NotebookPage(paperColor = page.paperColor) }
                    }
                    NotebookPageThumbnail(preview, Modifier.fillMaxSize(), bordered = false, pageAspect = itemAspect.takeIf { it > 0f })
                }
            } else {
                val shown = NotebookTemplateCatalog.inCategory(active, recent)
                items(shown, key = { it.id }) { paper ->
                    val name = templateName(paper)
                    val on = page.template == paper.id
                    SheetTile(name, on, shape, "select-template-${paper.id}", if (on) stringResource(R.string.editor_template_selected, name) else name, { onBuiltIn(paper.id) }) {
                        NotebookPageThumbnail(page.withoutTemplatePicture().copy(strokes = emptyList(), texts = emptyList(), images = emptyList(), blocks = emptyList(), template = paper.id),
                            Modifier.fillMaxSize(), bordered = false, pageAspect = notebook.widePageAspect)
                    }
                }
            }
        }
    }
}
