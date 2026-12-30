package com.allient.folio

import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.allient.folio.reader.PageParts
import com.allient.folio.reader.PartBox
import com.allient.folio.reader.PartOrder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

/** The ways to read a page by parts, and what each starts from. The names are kept while the dialog is open. */
internal enum class PartsMode(val preset: PageParts) { Article(PageParts.Article), Comic(PageParts.Comic), Custom(PageParts.even(2, 1, PartOrder.Columns)) }

/** Display → Page: whether a page is read whole or by parts. Each way opens the page first, to frame what is read. */
@Composable
internal fun ReaderPartsRow(parts: PageParts?, onWhole: () -> Unit, onOpen: (PartsMode) -> Unit) = ReaderFormatRow(stringResource(R.string.reader_parts)) {
    val mode = parts?.let { now -> PartsMode.entries.first { it == PartsMode.Custom || now.isKind(it.preset) } }
    ReaderAction(InkIcon.Paper, stringResource(R.string.reader_parts_off), Modifier.width(ReaderFormatCell), active = parts == null, tag = "Parts Off", onClick = onWhole)
    ReaderAction(InkIcon.PartsColumns, stringResource(R.string.reader_parts_article), Modifier.width(ReaderFormatCell), active = mode == PartsMode.Article, tag = "Parts Article") { onOpen(PartsMode.Article) }
    ReaderAction(InkIcon.PartsRowsFromRight, stringResource(R.string.reader_parts_comic), Modifier.width(ReaderFormatCell), active = mode == PartsMode.Comic, tag = "Parts Comic") { onOpen(PartsMode.Comic) }
    ReaderAction(InkIcon.Table, stringResource(R.string.reader_parts_custom), Modifier.width(ReaderFormatCell), active = mode == PartsMode.Custom, tag = "Parts Custom") { onOpen(PartsMode.Custom) }
}

private val OrderIcons = listOf(PartOrder.Rows to InkIcon.PartsRows, PartOrder.RowsFromRight to InkIcon.PartsRowsFromRight,
    PartOrder.Columns to InkIcon.PartsColumns, PartOrder.ColumnsFromRight to InkIcon.PartsColumnsFromRight)

/** The page as a picture and what it holds. */
@Composable
private fun pagePicture(session: PdfReaderSession, page: Int, crop: RectF?) = produceState<Pair<ImageBitmap, PartBox>?>(null, session, page) {
    value = withContext(Dispatchers.IO) {
        try {
            val frame = crop ?: session.contentBounds(page)
            val rendered = session.render(page, 1000)
            // Pdfium leaves what the page does not paint clear: on white paper it is the page.
            val paper = android.graphics.Bitmap.createBitmap(rendered.width, rendered.height, android.graphics.Bitmap.Config.ARGB_8888)
            android.graphics.Canvas(paper).apply { drawColor(android.graphics.Color.WHITE); drawBitmap(rendered, 0f, 0f, null) }
            rendered.recycle()
            paper.asImageBitmap() to frame.toPartBox()
        } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }
    }
}

/** The page with its parts numbered, the frame around them and their lines to drag; [PartsMode.Custom] adds the divisions, the orders and an area for each side. */
@Composable
internal fun PartsDialog(session: PdfReaderSession, page: Int, crop: RectF?, mode: PartsMode, parts: PageParts?, onDone: (PageParts) -> Unit, onDismiss: () -> Unit) {
    val start = remember(mode) { parts?.takeIf { mode == PartsMode.Custom || it.isKind(mode.preset) } ?: mode.preset.copy(area = parts?.area, evenArea = parts?.evenArea) }
    var stored by rememberSaveable(mode) { mutableStateOf(start.stored()) }
    val shown = PageParts.of(stored) ?: mode.preset
    val other = if (page + 1 < session.pageCount) page + 1 else page - 1
    val apart = shown.evenArea != null && other >= 0
    val picture by pagePicture(session, page, crop)
    val beside by pagePicture(session, other.coerceAtLeast(0), crop)
    val title = stringResource(when (mode) { PartsMode.Article -> R.string.reader_parts_article; PartsMode.Comic -> R.string.reader_parts_comic; PartsMode.Custom -> R.string.reader_parts })
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        FolioDialogSurface(Modifier.padding(16.dp).widthIn(max = 560.dp).fillMaxWidth().semantics { testTagsAsResourceId = true }.testTag("reader-parts-dialog")) {
            Column {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 6.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    InkToolButton(InkIcon.Close, stringResource(R.string.tools_close_named, title), onDismiss, Modifier.testTag("parts-close"), buttonSize = 48.dp)
                }
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).heightIn(min = 160.dp), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                        val sides = if (apart) listOf(page to picture, other to beside).sortedBy { it.first } else listOf(page to picture)
                        sides.forEach { (index, side) ->
                            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                side?.let { (image, content) ->
                                    PartsPicture(image, shown.areaOn(index) ?: content, shown, if (mode == PartsMode.Custom) .4f else .62f, if (index == page) "parts-page" else "parts-page-beside") { next, area ->
                                        stored = (if (area == null) next else next.framed(index, area)).stored()
                                    }
                                }
                                if (apart) Text("${index + 1}", Modifier.padding(top = 4.dp), fontSize = 13.sp, color = ChromeMuted)
                            }
                        }
                    }
                    if (mode == PartsMode.Custom) {
                        if (other >= 0) ReaderFormatRow(stringResource(R.string.reader_parts_area)) {
                            ReaderAction(InkIcon.Paper, stringResource(R.string.reader_parts_area_same), Modifier.width(120.dp), active = !apart, tag = "Parts Area Same") { stored = shown.copy(evenArea = null).stored() }
                            ReaderAction(InkIcon.SplitAnother, stringResource(R.string.reader_parts_area_sides), Modifier.width(120.dp), active = apart, enabled = picture != null && beside != null, tag = "Parts Area Sides") {
                                // Each side starts from the area there is, or from what its own page holds.
                                fun of(index: Int) = shown.areaOn(index) ?: (if (index == page) picture else beside)!!.second
                                val (odd, even) = if (page % 2 == 0) page to other else other to page
                                if (!apart) stored = shown.copy(area = of(odd), evenArea = of(even)).stored()
                            }
                        }
                        ReaderFormatRow(stringResource(R.string.reader_parts_division)) {
                            PageParts.Layouts.forEach { (columns, rows) ->
                                val on = shown.columns == columns && shown.rows == rows
                                val label = stringResource(R.string.reader_parts_layout, columns, rows)
                                DivisionButton(columns, rows, on, label) { stored = PageParts.even(columns, rows, shown.order).copy(area = shown.area, evenArea = shown.evenArea).stored() }
                            }
                        }
                        ReaderFormatRow(stringResource(R.string.reader_parts_order)) {
                            OrderIcons.forEach { (order, icon) ->
                                InkToolButton(icon, orderLabel(order), { stored = shown.copy(order = order).stored() },
                                    Modifier.padding(end = 4.dp).testTag("parts-order-${order.name}"), selected = shown.order == order, buttonSize = 48.dp)
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.End) {
                    TextButton({ stored = mode.preset.stored() }, Modifier.testTag("parts-reset"), enabled = shown != mode.preset) { Text(stringResource(R.string.reader_reset)) }
                    Spacer(Modifier.width(8.dp))
                    Button({ onDone(shown) }, Modifier.testTag("parts-done")) { Text(stringResource(R.string.reader_parts_use)) }
                }
            }
        }
    }
}

@Composable
private fun orderLabel(order: PartOrder) = stringResource(when (order) {
    PartOrder.Rows -> R.string.reader_parts_rows
    PartOrder.RowsFromRight -> R.string.reader_parts_rows_right
    PartOrder.Columns -> R.string.reader_parts_columns
    PartOrder.ColumnsFromRight -> R.string.reader_parts_columns_right
})

@Composable
private fun DivisionButton(columns: Int, rows: Int, on: Boolean, label: String, onClick: () -> Unit) {
    val ink = if (on) FolioColors.SageStrong else ChromeInk
    Box(Modifier.padding(end = 4.dp).size(48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.RadioButton, onClick = onClick)
        .then(if (on) Modifier.border(2.dp, FolioColors.SageStrong, RoundedCornerShape(12.dp)) else Modifier)
        .testTag("parts-$columns-$rows").semantics { contentDescription = label; selected = on }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(20.dp, 26.dp)) {
            val line = 1.5.dp.toPx()
            drawRect(ink, style = Stroke(line))
            for (i in 1 until columns) drawLine(ink, Offset(size.width * i / columns, 0f), Offset(size.width * i / columns, size.height), line)
            for (i in 1 until rows) drawLine(ink, Offset(0f, size.height * i / rows), Offset(size.width, size.height * i / rows), line)
        }
    }
}

/** The frame's edges and the lines in it, along one direction: which one is nearest to [at], within [reach] of it. 0 and the last are the edges. */
private fun nearest(lines: List<Float>, from: Float, length: Float, at: Float, reach: Float): Int? =
    lines.indices.minByOrNull { abs(from + lines[it] * length - at) }?.takeIf { abs(from + lines[it] * length - at) <= reach }

/**
 * The page with what is read of it lit, the lines between its parts and their numbers. An edge of the frame or a line is
 * dragged by itself, a corner or a crossing both ways. [onChange] gets the lines and, when the frame moved, its new place.
 */
@Composable
private fun PartsPicture(image: ImageBitmap, area: PartBox, parts: PageParts, high: Float, tag: String, onChange: (PageParts, PartBox?) -> Unit) {
    val latest by rememberUpdatedState(parts)
    val frame by rememberUpdatedState(area)
    val change by rememberUpdatedState(onChange)
    val measurer = rememberTextMeasurer()
    val accent = FolioColors.SageStrong; val onAccent = FolioColors.OnAccent; val shade = FolioColors.Ink
    // On a phone everything under the page stays in sight too.
    val tallest = with(androidx.compose.ui.platform.LocalDensity.current) { (androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height * high).toDp() }.coerceIn(160.dp, 640.dp)
    Box(Modifier.heightIn(max = tallest).aspectRatio(image.width.toFloat() / image.height, matchHeightConstraintsFirst = true).border(1.dp, ChromeLine)) {
        Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        Canvas(Modifier.fillMaxSize().testTag(tag).pointerInput(Unit) {
            var column: Int? = null; var row: Int? = null
            var at = Offset.Zero
            detectDragGestures(onDragStart = { start ->
                at = start
                val reach = 28.dp.toPx() / size.width; val reachDown = 28.dp.toPx() / size.height
                val x = start.x / size.width; val y = start.y / size.height
                val near = x in frame.left - reach..frame.right + reach && y in frame.top - reachDown..frame.bottom + reachDown
                column = if (near) nearest(listOf(0f) + latest.across + 1f, frame.left, frame.width, x, reach) else null
                row = if (near) nearest(listOf(0f) + latest.down + 1f, frame.top, frame.height, y, reachDown) else null
            }) { touch, amount ->
                if (column == null && row == null) return@detectDragGestures
                touch.consume(); at += amount
                val x = at.x / size.width; val y = at.y / size.height
                val left = when (column) { 0 -> true; latest.columns -> false; else -> null }; val top = when (row) { 0 -> true; latest.rows -> false; else -> null }
                val moved = if (left != null || top != null) frame.dragged(left, top, x, y) else null
                var next = latest
                column?.takeIf { left == null }?.let { next = next.withAcross(it - 1, (x - frame.left) / frame.width) }
                row?.takeIf { top == null }?.let { next = next.withDown(it - 1, (y - frame.top) / frame.height) }
                change(next, moved)
            }
        }) {
            val left = area.left * size.width; val top = area.top * size.height
            val right = area.right * size.width; val bottom = area.bottom * size.height
            val veil = shade.copy(alpha = .45f)
            drawRect(veil, Offset.Zero, Size(size.width, top)); drawRect(veil, Offset(0f, bottom), Size(size.width, size.height - bottom))
            drawRect(veil, Offset(0f, top), Size(left, bottom - top)); drawRect(veil, Offset(right, top), Size(size.width - right, bottom - top))
            val line = 1.5.dp.toPx(); val dashes = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
            val xs = (listOf(0f) + parts.across + 1f).map { left + (right - left) * it }; val ys = (listOf(0f) + parts.down + 1f).map { top + (bottom - top) * it }
            xs.forEach { drawLine(accent, Offset(it, top), Offset(it, bottom), line, pathEffect = dashes) }
            ys.forEach { drawLine(accent, Offset(left, it), Offset(right, it), line, pathEffect = dashes) }
            // Where a finger takes hold: every corner and crossing.
            val arm = minOf(12.dp.toPx(), (right - left) / parts.columns / 3, (bottom - top) / parts.rows / 3); val thick = 4.dp.toPx()
            xs.forEach { x -> ys.forEach { y ->
                drawLine(accent, Offset((x - arm).coerceAtLeast(left), y), Offset((x + arm).coerceAtMost(right), y), thick, StrokeCap.Square)
                drawLine(accent, Offset(x, (y - arm).coerceAtLeast(top)), Offset(x, (y + arm).coerceAtMost(bottom)), thick, StrokeCap.Square)
            } }
            parts.boxes(area).forEachIndexed { index, box ->
                val centre = Offset((box.left + box.right) / 2 * size.width, (box.top + box.bottom) / 2 * size.height)
                drawCircle(accent, 13.dp.toPx(), centre)
                val words = measurer.measure("${index + 1}", TextStyle(onAccent, 14.sp, FontWeight.SemiBold))
                drawText(words, topLeft = Offset(centre.x - words.size.width / 2f, centre.y - words.size.height / 2f))
            }
        }
    }
}
