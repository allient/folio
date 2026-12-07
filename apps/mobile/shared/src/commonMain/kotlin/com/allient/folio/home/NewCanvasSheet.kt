package com.allient.folio.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.allient.folio.FolioBrand
import com.allient.folio.InfinitePaper
import com.allient.folio.NewCanvas
import com.allient.folio.infinitePaperColorName
import com.allient.folio.infinitePaperPatternName
import knotes.shared.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * The New canvas sheet, in the language of [NewNoteSheet] and kept apart from it: no size, orientation or page
 * templates. A live preview of the paper and the name on top; one flat bar with paper colour, pattern spacing and where
 * the canvas opens; then a centred grid of the paper patterns. The choice is the paper's own template string
 * (`inf-<pattern>:<colour>:<spacing>`), so nothing new is stored.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NewCanvasSheet(
    name: String, onName: (String) -> Unit, template: String, onTemplate: (String) -> Unit,
    openingZoom: Float, onOpeningZoom: ((Float) -> Unit)?, onClose: () -> Unit, onCreate: () -> Unit,
) {
    val paper = remember(template) { InfinitePaper.parse(template) ?: InfinitePaper() }
    val primary = MaterialTheme.colorScheme.primary
    BoxWithConstraints(Modifier.fillMaxSize().background(FolioBrand.Cream), contentAlignment = Alignment.TopCenter) {
        val wide = maxWidth >= 600.dp
        val pinned = maxHeight >= 560.dp
        val sideBySide = wide && !pinned
        val previewDescription = stringResource(Res.string.new_note_preview)
        val preview: @Composable () -> Unit = {
            Canvas(Modifier.fillMaxSize().clip(RoundedCornerShape(6.dp)).testTag("infinite-paper-preview").semantics { contentDescription = previewDescription }) { drawInfinitePaper(paper, 1.6f) }
        }
        val nameField: @Composable () -> Unit = {
            OutlinedTextField(name, onName, Modifier.fillMaxWidth().testTag("new-notebook-name"), singleLine = true,
                placeholder = { Text(stringResource(Res.string.home_notebook_name)) }, shape = RoundedCornerShape(12.dp),
                trailingIcon = { if (name.isNotEmpty()) HomeIconButton(Symbol.Close, stringResource(Res.string.home_clear_name), false, { onName("") }, tag = "clear-name") })
            Text(stringResource(Res.string.home_infinite_detail), Modifier.padding(top = 8.dp), fontSize = 12.sp, lineHeight = 16.sp, color = HomeMuted, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        val topBand: @Composable () -> Unit = {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(if (wide) 130.dp else 112.dp, if (wide) 124.dp else 136.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.fillMaxSize(.9f).border(1.dp, FolioBrand.Hairline, RoundedCornerShape(6.dp))) { preview() }
                }
                Column(Modifier.weight(1f)) { nameField() }
            }
        }
        val bar: @Composable (Boolean) -> Unit = { flow ->
            fun swatch(id: String): @Composable () -> Unit = { Box(Modifier.size(20.dp).clip(CircleShape).background(Color(InfinitePaper.colorArgb(id))).border(1.dp, HomeLine, CircleShape)) }
            val spacingLabel = stringResource(Res.string.home_spacing, paper.spacing)
            val opensAt = stringResource(Res.string.home_opens_at, NewCanvas.zoomLabel(NewCanvas.nearestZoom(openingZoom)))
            Column(Modifier.fillMaxWidth().background(Color(0xFFEEE8D9))) {
                HorizontalDivider(color = FolioBrand.Hairline)
                val triggers: @Composable () -> Unit = {
                    FlatSelect("infinite-paper-color", stringResource(Res.string.new_note_colour), InfinitePaper.colors.map { Choice(it.first, infinitePaperColorName(it.first), swatch(it.first)) }, paper.color,
                        { onTemplate(paper.copy(color = it).template) }, swatch(paper.color))
                    if (paper.pattern != "blank") FlatSelect("infinite-paper-spacing", "", NewCanvas.spacings.map { Choice("$it", "$it") }, "${paper.spacing}",
                        { onTemplate(paper.copy(spacing = it.toInt()).template) }, null, triggerLabel = { spacingLabel })
                    // Issue #14: the zoom canvases open at (one setting for every canvas, also in the editor's Zoom panel).
                    if (onOpeningZoom != null) {
                        val nearest = NewCanvas.nearestZoom(openingZoom)
                        FlatSelect("infinite-opening-zoom", "", NewCanvas.zoomLevels.map { Choice("$it", NewCanvas.zoomLabel(it)) }, "$nearest",
                            { onOpeningZoom(it.toFloat()) }, null, triggerLabel = { opensAt })
                    }
                }
                // On a short tablet the bar sits in a narrow column, so it wraps instead of scrolling.
                if (flow) FlowRow(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) { triggers() }
                else Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { triggers() }
                HorizontalDivider(color = FolioBrand.Hairline)
            }
        }
        val grid: @Composable () -> Unit = {
            TemplateGrid(wide) {
                if (!pinned && !sideBySide) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "top") { topBand() }
                    item(span = { GridItemSpan(maxLineSpan) }, key = "bar") { bar(false) }
                }
                items(InfinitePaper.patterns.map { it.first }, key = { it }) { id ->
                    val on = id == paper.pattern
                    val label = infinitePaperPatternName(id)
                    val description = if (on) stringResource(Res.string.home_selected_suffix, label) else label
                    Column(Modifier.clickable { onTemplate(paper.copy(pattern = id).template) }.testTag("infinite-paper-$id").semantics { contentDescription = description }) {
                        Canvas(Modifier.fillMaxWidth().aspectRatio(.8f).clip(RoundedCornerShape(6.dp)).border(if (on) 2.dp else 1.dp, if (on) primary else FolioBrand.Hairline, RoundedCornerShape(6.dp))) {
                            drawInfinitePaper(paper.copy(pattern = id), 1.6f)
                        }
                        Text(label, Modifier.fillMaxWidth().padding(top = 4.dp), fontSize = 11.sp, lineHeight = 14.sp, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                            color = if (on) primary else HomeInk, fontWeight = if (on) FontWeight.Medium else FontWeight.Normal)
                    }
                }
            }
        }
        Column(Modifier.widthIn(max = if (sideBySide) 1000.dp else 640.dp).fillMaxSize()) {
            SheetHeader(stringResource(Res.string.home_new_canvas), name.isNotBlank(), onClose, onCreate)
            if (sideBySide) {
                Row(Modifier.fillMaxSize()) {
                    Column(Modifier.width(350.dp).padding(start = 16.dp, end = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.fillMaxWidth().height(150.dp), contentAlignment = Alignment.Center) { Box(Modifier.fillMaxHeight().aspectRatio(.8f).border(1.dp, FolioBrand.Hairline, RoundedCornerShape(6.dp))) { preview() } }
                        nameField()
                        bar(true)
                    }
                    Column(Modifier.weight(1f)) { grid() }
                }
            } else {
                if (pinned) {
                    Box(Modifier.padding(horizontal = 16.dp)) { topBand() }
                    Spacer(Modifier.height(10.dp)); bar(false); Spacer(Modifier.height(14.dp))
                }
                grid()
            }
        }
    }
}
