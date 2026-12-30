package com.allient.folio.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.allient.folio.InfinitePaper
import com.allient.folio.NewCanvas
import com.allient.folio.NewNotePage
import com.allient.folio.PagePaper
import com.allient.folio.infinitePaperColorName
import com.allient.folio.infinitePaperPatternName
import knotes.shared.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * The New canvas sheet: the same frame as [NewNoteSheet] ([SheetScaffold], [FlatBar], [SheetTabs], [SheetTile]), kept apart
 * from it: no size, orientation or page templates. The bar has paper colour, pattern spacing and where the canvas opens;
 * the grid is the paper patterns, drawn with the chosen colour and spacing. The choice is the paper's own template string
 * (`inf-<pattern>:<colour>:<spacing>`), so nothing new is stored;
 * with [endlessPage] it also chooses whether the canvas grows every way or only downward ([InfinitePaper.fixedWidth]).
 */
@Composable
internal fun NewCanvasSheet(
    name: String, onName: (String) -> Unit, template: String, onTemplate: (String) -> Unit,
    openingZoom: Float, onOpeningZoom: ((Float) -> Unit)?, onClose: () -> Unit, onCreate: () -> Unit,
    colourBook: PaperColourBook = PaperColourBook(), colourPicker: ColourPicker? = null, endlessPage: Boolean = false,
) {
    val paper = remember(template) { InfinitePaper.parse(template) ?: InfinitePaper() }
    val spacingLabel = stringResource(Res.string.home_spacing, paper.spacing)
    val opensAt = stringResource(Res.string.home_opens_at, NewCanvas.zoomLabel(openingZoom))
    SheetScaffold(
        title = stringResource(Res.string.home_new_canvas), name = name, onName = onName, onClose = onClose, onCreate = onCreate,
        // The same tall tile as a page's, with the canvas paper in it.
        previewShape = NewNotePage.PORTRAIT_SHAPE, previewTag = "infinite-paper-preview", previewDescription = stringResource(Res.string.new_canvas_preview),
        caption = stringResource(if (paper.fixedWidth) Res.string.new_canvas_caption_endless else Res.string.new_canvas_caption, infinitePaperPatternName(paper.pattern)),
        preview = { Canvas(Modifier.fillMaxSize()) { drawInfinitePaper(paper, 1.6f) } },
        bar = { flow ->
            FlatBar(flow) {
                if (endlessPage) FlatSelect("infinite-growth", stringResource(Res.string.new_canvas_growth), listOf(Choice("free", stringResource(Res.string.new_canvas_every_way)), Choice("down", stringResource(Res.string.new_canvas_downward))),
                    if (paper.fixedWidth) "down" else "free", { onTemplate(paper.copy(fixedWidth = it == "down").template) }, null)
                PaperColourField("infinite-paper-color", stringResource(Res.string.new_note_colour), paper.color, colourBook, colourPicker, false) { id -> onTemplate(paper.copy(color = id).template) }
                if (paper.pattern != "blank") FlatSelect("infinite-paper-spacing", "", NewCanvas.spacings.map { Choice("$it", "$it", description = stringResource(Res.string.home_spacing, it)) }, "${paper.spacing}",
                    { onTemplate(paper.copy(spacing = it.toInt()).template) }, null, triggerLabel = { spacingLabel })
                // Issue #14: the zoom canvases open at (one setting for every canvas, also in the editor's Zoom panel).
                if (onOpeningZoom != null && !paper.fixedWidth) FlatSelect("infinite-opening-zoom", "", NewCanvas.zoomLevels.map { Choice("$it", NewCanvas.zoomLabel(it)) }, "${NewCanvas.nearestZoom(openingZoom)}",
                    { onOpeningZoom(it.toFloat()) }, null, triggerLabel = { opensAt })
            }
        },
        tabs = { SheetTabs(listOf("paper" to stringResource(Res.string.new_canvas_tab_paper)), "paper", {}, "new-canvas-tab") },
    ) {
        items(InfinitePaper.patterns.map { it.first }, key = { it }) { id ->
            val on = id == paper.pattern
            val label = infinitePaperPatternName(id)
            SheetTile(label, on, NewNotePage.PORTRAIT_SHAPE, "infinite-paper-$id", if (on) stringResource(Res.string.home_selected_suffix, label) else label, { onTemplate(paper.copy(pattern = id).template) }) {
                Canvas(Modifier.fillMaxSize()) { drawInfinitePaper(paper.copy(pattern = id), 1.6f) }
            }
        }
    }
}
