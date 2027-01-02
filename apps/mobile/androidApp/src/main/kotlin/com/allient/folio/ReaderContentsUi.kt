package com.allient.folio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Trash2
import com.allient.folio.reader.ReaderContentsEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The outline with every list of siblings turned around: last chapter first, and the same inside each chapter. */
internal fun reversedContents(entries: List<ReaderContentsEntry>): List<ReaderContentsEntry> =
    entries.asReversed().map { it.copy(children = reversedContents(it.children)) }

/** Ids of the chapters that have sections inside them (the ones that can be opened or closed). */
internal fun contentsParentIds(entries: List<ReaderContentsEntry>): List<String> =
    entries.flatMap { (if (it.children.isNotEmpty()) listOf(it.id) else emptyList()) + contentsParentIds(it.children) }

/** Every entry of the outline in reading order, whatever its depth: what a text filter searches. */
internal fun flattenContents(entries: List<ReaderContentsEntry>): List<ReaderContentsEntry> =
    entries.flatMap { listOf(it) + flattenContents(it.children) }

/**
 * One page as a grid cell: a picture of the page with its ink on top, the page number and, for handwriting, a delete
 * button. The grid is lazy, so only the rows on screen render their pages, one at a time on a worker.
 */
@Composable
internal fun PageCell(
    session: PdfReaderSession, page: Int, anchors: List<String>, colors: List<Int>, current: Boolean,
    modifier: Modifier, tag: String, onOpen: () -> Unit, onDelete: (() -> Unit)? = null,
) {
    val key = "${System.identityHashCode(session)}:$page:${anchors.size}:${colors.hashCode()}"
    val thumbnail by produceState<ImageBitmap?>(HandwritingThumbnails.get(key), key) {
        if (value != null) return@produceState
        // A fast fling passes many cells: waiting a moment first lets the ones already gone cancel before they cost a render.
        delay(120)
        value = HandwritingThumbnails.mutex.withLock {
            HandwritingThumbnails.get(key) ?: withContext(Dispatchers.IO) {
                try { handwritingThumbnail(session, page, anchors, colors)?.asImageBitmap()?.also { HandwritingThumbnails.put(key, it) } }
                catch (error: CancellationException) { throw error }
                catch (error: Throwable) { null }
            }
        }
    }
    Column(modifier.clickable(onClick = onOpen).testTag(tag).semantics { selected = current }, horizontalAlignment = Alignment.CenterHorizontally) {
        val picture = thumbnail
        Surface(
            Modifier.fillMaxWidth().aspectRatio(picture?.let { it.width.toFloat() / it.height } ?: .72f),
            shape = RoundedCornerShape(6.dp), border = BorderStroke(if (current) 2.dp else 1.dp, if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
            color = MaterialTheme.colorScheme.surfaceVariant,
        ) {
            if (picture != null) Image(picture, null, Modifier.clip(RoundedCornerShape(6.dp)), contentScale = ContentScale.Fit)
            else Box(Modifier.background(MaterialTheme.colorScheme.surfaceVariant))
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.reader_page_number, session.order.of(page) + 1), Modifier.weight(1f).padding(start = 4.dp), fontSize = 13.sp, maxLines = 1,
                fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal)
            val delete = stringResource(R.string.reader_delete)
            if (onDelete != null) IconButton(onClick = onDelete, Modifier.semantics { contentDescription = delete }) { Icon(Lucide.Trash2, null, Modifier.size(20.dp)) }
        }
    }
}

/** Finished thumbnails, at most 8 MB, so scrolling back shows them at once; pages render one at a time (the mutex) as Pdfium is single-file anyway. */
private object HandwritingThumbnails {
    val mutex = Mutex()
    private val cache = object : android.util.LruCache<String, ImageBitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }
    fun get(key: String): ImageBitmap? = synchronized(cache) { cache.get(key) }
    fun put(key: String, value: ImageBitmap) { synchronized(cache) { cache.put(key, value) } }
}

/** The page at thumbnail size on white paper, with each stroke of [anchors] drawn over it in its own colour. */
private fun handwritingThumbnail(session: PdfReaderSession, page: Int, anchors: List<String>, colors: List<Int>): Bitmap? {
    val rendered = session.render(page, 240)
    val out = Bitmap.createBitmap(rendered.width, rendered.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    canvas.drawColor(android.graphics.Color.WHITE)
    canvas.drawBitmap(rendered, 0f, 0f, null)
    rendered.recycle()
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; strokeWidth = (out.width * .006f).coerceAtLeast(2f) }
    val path = Path()
    session.projectAll(page, anchors).forEachIndexed { index, strokes ->
        paint.color = colors.getOrElse(index) { android.graphics.Color.BLACK }
        strokes.forEach { points ->
            if (points.size < 2) return@forEach
            path.reset(); path.moveTo(points[0].x * out.width, points[0].y * out.height)
            for (i in 1 until points.size) path.lineTo(points[i].x * out.width, points[i].y * out.height)
            canvas.drawPath(path, paint)
        }
    }
    return out
}

/** Cells per row of the handwriting grid: more when the panel takes the whole width. */
internal fun columnsForInk(full: Boolean, width: androidx.compose.ui.unit.Dp): Int = if (full) 4 else if (width >= 600.dp) 3 else 2

/**
 * An annotation: its kind's icon beside the marked words (and the note, if there is one), cut after [maxLines] lines,
 * then the date and page with Delete on the right.
 */
@Composable
internal fun AnnotationRow(
    quote: String, note: String, createdAt: Long, pageLabel: String?, maxLines: Int,
    onOpen: () -> Unit, onDelete: () -> Unit,
) {
    val date = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", androidx.compose.ui.platform.LocalConfiguration.current.locales[0]).format(java.util.Date(createdAt))
    val overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
    Column(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 20.dp, top = 14.dp, end = 8.dp, bottom = 2.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(TextPenIcon, null, Modifier.padding(top = 2.dp).size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val words = quote.trim().ifBlank { note.trim() }
                if (words.isNotBlank()) Text(words, maxLines = maxLines, overflow = overflow)
                if (quote.isNotBlank() && note.isNotBlank()) Text(note.trim(), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = maxLines, overflow = overflow)
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(listOfNotNull(date, pageLabel).joinToString("  "), Modifier.weight(1f).padding(start = 34.dp), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val delete = stringResource(R.string.reader_delete)
            IconButton(onClick = onDelete, Modifier.semantics { contentDescription = delete }) { Icon(Lucide.Trash2, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

/** Lucide's "text-pen" (this build of Lucide predates it): lines of text and a pen writing beside them. */
internal val TextPenIcon: ImageVector by lazy {
    ImageVector.Builder("text-pen", 24.dp, 24.dp, 24f, 24f).apply {
        path(stroke = SolidColor(androidx.compose.ui.graphics.Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
            moveTo(3f, 6f); horizontalLineTo(15f)
            moveTo(3f, 12f); horizontalLineTo(8f)
            moveTo(3f, 18f); horizontalLineTo(8f)
            moveTo(10f, 20f); lineTo(10.8f, 16.4f); lineTo(18.4f, 8.8f); lineTo(21.2f, 11.6f); lineTo(13.6f, 19.2f); close()
        }
    }.build()
}
