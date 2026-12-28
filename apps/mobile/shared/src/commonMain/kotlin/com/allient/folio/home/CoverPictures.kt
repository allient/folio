package com.allient.folio.home

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.allient.folio.NotebookCovers
import com.allient.folio.coverCloth
import com.allient.folio.drawBookFold
import com.allient.folio.drawCoverArt
import knotes.shared.generated.resources.Res
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.decodeToImageBitmap
import kotlin.math.roundToInt

/**
 * The covers as finished pictures. A cloth is hundreds of threads: drawn again on every frame, a shelf of them scrolled
 * slowly. Each cover is painted once per size on a worker. The cache itself is used on the main thread only.
 */
internal object CoverPictures {
    private data class Key(val cover: String, val size: IntSize)
    private val kept = LinkedHashMap<Key, ImageBitmap>()
    /** Pixels kept in all: 24 MB, about a full set of shelves on a tablet. */
    private const val LIMIT = 6_000_000

    fun ready(cover: String, size: IntSize): ImageBitmap? {
        val key = Key(cover, size)
        // Put back at the end: the first ones are those not used for longest.
        return kept.remove(key)?.also { kept[key] = it }
    }

    suspend fun paint(cover: String, size: IntSize): ImageBitmap = ready(cover, size) ?: withContext(Dispatchers.Default) { book(size, painting(cover)) { drawCoverArt(cover, it) } }.also { keep(Key(cover, size), it) }

    /** What [draw] paints as a book. */
    fun book(size: IntSize, picture: ImageBitmap?, draw: DrawScope.(ImageBitmap?) -> Unit): ImageBitmap =
        ImageBitmap(size.width, size.height).also { painted ->
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(painted), Size(size.width.toFloat(), size.height.toFloat())) {
                // The corners are part of the picture: clipping every book to this uneven shape on each frame is slow too.
                val corners = Path().apply { addOutline(BookShape.createOutline(this@draw.size, layoutDirection, this@draw)) }
                clipPath(corners) { draw(picture); drawBookFold() }
            }
            painted.prepareToDraw()
        }

    /** The picture of a cover that is a painting; null for a drawing, or when the file cannot be read, and then plain cloth shows. */
    suspend fun painting(cover: String): ImageBitmap? {
        val name = NotebookCovers.artOf(cover)?.takeIf { it in NotebookCovers.PAINTINGS } ?: return null
        return try { Res.readBytes("files/covers/$name.webp").decodeToImageBitmap() } catch (error: CancellationException) { throw error } catch (error: Exception) { null }
    }

    private fun keep(key: Key, picture: ImageBitmap) {
        kept[key] = picture
        while (kept.size > 1 && kept.values.sumOf { it.width * it.height } > LIMIT) kept.remove(kept.keys.first())
    }
}

/**
 * The cover [choice] ([NotebookCovers]) as a picture of a book, [width] pixels wide, for what is not drawn with Compose, as the
 * page of FolioDrop. [own] is the person's picture when the choice is one; cloth shows without it. On a worker, never kept.
 */
suspend fun coverPicture(choice: String, width: Int, own: ImageBitmap? = null): ImageBitmap {
    val size = IntSize(width, (width * NotebookCovers.SHAPE).roundToInt())
    if (NotebookCovers.ownImage(choice) == null) return CoverPictures.book(size, CoverPictures.painting(choice)) { drawCoverArt(choice, it) }
    return CoverPictures.book(size, own) { picture ->
        drawRect(coverCloth("sage"))
        if (picture != null) {
            // Fills the book; what is too much is cut off evenly on both sides.
            val scale = maxOf(this.size.width / picture.width, this.size.height / picture.height)
            val part = IntSize((this.size.width / scale).roundToInt().coerceIn(1, picture.width), (this.size.height / scale).roundToInt().coerceIn(1, picture.height))
            drawImage(picture, IntOffset((picture.width - part.width) / 2, (picture.height - part.height) / 2), part, dstSize = size, filterQuality = FilterQuality.High)
        }
    }
}
