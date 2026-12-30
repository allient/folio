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

/** Display → Page: whether a page is read whole or by parts. */
@Composable
internal fun ReaderPartsRow(parts: PageParts?, onUse: (PageParts?) -> Unit, onCustom: () -> Unit) = ReaderFormatRow(stringResource(R.string.reader_parts)) {
    val known = parts == PageParts.Article || parts == PageParts.Comic
    ReaderAction(InkIcon.Paper, stringResource(R.string.reader_parts_off), Modifier.width(90.dp), active = parts == null, tag = "Parts Off") { onUse(null) }
    ReaderAction(InkIcon.PartsColumns, stringResource(R.string.reader_parts_article), Modifier.width(90.dp), active = parts == PageParts.Article, tag = "Parts Article") { onUse(PageParts.Article) }
    ReaderAction(InkIcon.PartsRowsFromRight, stringResource(R.string.reader_parts_comic), Modifier.width(90.dp), active = parts == PageParts.Comic, tag = "Parts Comic") { onUse(PageParts.Comic) }
    ReaderAction(InkIcon.Table, stringResource(R.string.reader_parts_custom), Modifier.width(110.dp), active = parts != null && !known, tag = "Parts Custom") { onCustom() }
}

private val OrderIcons = listOf(PartOrder.Rows to InkIcon.PartsRows, PartOrder.RowsFromRight to InkIcon.PartsRowsFromRight,
    PartOrder.Columns to InkIcon.PartsColumns, PartOrder.ColumnsFromRight to InkIcon.PartsColumnsFromRight)

/** The person's own division: the page with its parts numbered, their lines to drag, and under it the divisions and the orders. */
@Composable
internal fun PartsDialog(session: PdfReaderSession, page: Int, crop: RectF?, parts: PageParts?, onDone: (PageParts) -> Unit, onDismiss: () -> Unit) {
    var stored by rememberSaveable { mutableStateOf((parts ?: PageParts.even(2, 1, PartOrder.Columns)).stored()) }
    val shown = PageParts.of(stored) ?: PageParts.Article
    val picture by produceState<Pair<ImageBitmap, PartBox>?>(null, session, page) {
        value = withContext(Dispatchers.IO) {
            try {
                val frame = crop ?: session.contentBounds(page)
                val rendered = session.render(page, 700)
                // Pdfium leaves what the page does not paint clear: on white paper it is the page.
                val paper = android.graphics.Bitmap.createBitmap(rendered.width, rendered.height, android.graphics.Bitmap.Config.ARGB_8888)
                android.graphics.Canvas(paper).apply { drawColor(android.graphics.Color.WHITE); drawBitmap(rendered, 0f, 0f, null) }
                rendered.recycle()
                paper.asImageBitmap() to PartBox(frame.left, frame.top, frame.right, frame.bottom)
            } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }
        }
    }
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        FolioDialogSurface(Modifier.padding(16.dp).widthIn(max = 560.dp).fillMaxWidth().semantics { testTagsAsResourceId = true }.testTag("reader-parts-dialog")) {
            Column(Modifier.padding(vertical = 16.dp)) {
                Text(stringResource(R.string.reader_parts), Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleMedium)
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp).heightIn(min = 160.dp), contentAlignment = Alignment.Center) {
                        picture?.let { (image, frame) -> PartsPicture(image, frame, shown) { stored = it.stored() } }
                    }
                    ReaderFormatRow(stringResource(R.string.reader_parts_division)) {
                        PageParts.Layouts.forEach { (columns, rows) ->
                            val on = shown.columns == columns && shown.rows == rows
                            val label = stringResource(R.string.reader_parts_layout, columns, rows)
                            DivisionButton(columns, rows, on, label) { stored = PageParts.even(columns, rows, shown.order).stored() }
                        }
                    }
                    ReaderFormatRow(stringResource(R.string.reader_parts_order)) {
                        OrderIcons.forEach { (order, icon) ->
                            InkToolButton(icon, orderLabel(order), { stored = shown.copy(order = order).stored() },
                                Modifier.padding(end = 4.dp).testTag("parts-order-${order.name}"), selected = shown.order == order, buttonSize = 48.dp)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onDismiss) { Text(stringResource(R.string.reader_cancel)) }
                    TextButton({ onDone(shown) }, Modifier.testTag("parts-done")) { Text(stringResource(R.string.reader_parts_use)) }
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

/** The page with what is read of it lit, the lines between its parts and their numbers. A line is dragged where the page has its own gap. */
@Composable
private fun PartsPicture(image: ImageBitmap, frame: PartBox, parts: PageParts, onChange: (PageParts) -> Unit) {
    val latest by rememberUpdatedState(parts)
    val measurer = rememberTextMeasurer()
    val accent = FolioColors.SageStrong; val onAccent = FolioColors.OnAccent; val shade = FolioColors.Ink
    // On a phone everything under the page stays in sight too.
    val tallest = with(androidx.compose.ui.platform.LocalDensity.current) { (androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height * .4f).toDp() }.coerceIn(160.dp, 400.dp)
    Box(Modifier.heightIn(max = tallest).aspectRatio(image.width.toFloat() / image.height, matchHeightConstraintsFirst = true).border(1.dp, ChromeLine)) {
        Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        Canvas(Modifier.fillMaxSize().testTag("parts-page").pointerInput(frame) {
            var held: Pair<Boolean, Int>? = null
            var at = Offset.Zero
            detectDragGestures(onDragStart = { start ->
                at = start
                val x = (start.x / size.width - frame.left) / frame.width; val y = (start.y / size.height - frame.top) / frame.height
                val across = latest.across.withIndex().minByOrNull { abs(it.value - x) }?.let { (true to it.index) to abs(it.value - x) * frame.width * size.width }
                val down = latest.down.withIndex().minByOrNull { abs(it.value - y) }?.let { (false to it.index) to abs(it.value - y) * frame.height * size.height }
                held = listOfNotNull(across, down).minByOrNull { it.second }?.takeIf { it.second <= 28.dp.toPx() }?.first
            }, onDragEnd = { held = null }, onDragCancel = { held = null }) { change, amount ->
                val (sideways, index) = held ?: return@detectDragGestures
                change.consume(); at += amount
                onChange(if (sideways) latest.withAcross(index, (at.x / size.width - frame.left) / frame.width) else latest.withDown(index, (at.y / size.height - frame.top) / frame.height))
            }
        }) {
            val left = frame.left * size.width; val top = frame.top * size.height
            val right = frame.right * size.width; val bottom = frame.bottom * size.height
            val veil = shade.copy(alpha = .28f)
            drawRect(veil, Offset.Zero, Size(size.width, top)); drawRect(veil, Offset(0f, bottom), Size(size.width, size.height - bottom))
            drawRect(veil, Offset(0f, top), Size(left, bottom - top)); drawRect(veil, Offset(right, top), Size(size.width - right, bottom - top))
            val line = 2.dp.toPx()
            drawRect(accent, Offset(left, top), Size(right - left, bottom - top), style = Stroke(line))
            parts.across.forEach { val x = left + (right - left) * it; drawLine(accent, Offset(x, top), Offset(x, bottom), line) }
            parts.down.forEach { val y = top + (bottom - top) * it; drawLine(accent, Offset(left, y), Offset(right, y), line) }
            parts.boxes(frame).forEachIndexed { index, box ->
                val centre = Offset((box.left + box.right) / 2 * size.width, (box.top + box.bottom) / 2 * size.height)
                drawCircle(accent, 13.dp.toPx(), centre)
                val words = measurer.measure("${index + 1}", TextStyle(onAccent, 14.sp, FontWeight.SemiBold))
                drawText(words, topLeft = Offset(centre.x - words.size.width / 2f, centre.y - words.size.height / 2f))
            }
        }
    }
}
