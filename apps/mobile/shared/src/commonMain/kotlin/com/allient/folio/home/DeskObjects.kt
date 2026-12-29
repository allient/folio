package com.allient.folio.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.allient.folio.PagePaper
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.allient.folio.FolioColors

/**
 * What a library item is, told by its shape instead of a badge: a notebook has a cloth spine and page edges, a canvas is
 * one rounded sheet with no edges to run out of, an EPUB is a bound book, a PDF loose sheets. A notebook with a chosen cover
 * lies closed ([Cover]): its content is the whole book, drawn by [NotebookCover].
 */
enum class DeskShape { Notebook, Cover, Canvas, Book, Sheets }

/**
 * Bookcloth, the colours of spines and covers. Like paper they belong to the object, not to the interface, so they are the
 * same in both themes. A folder's items share its cloth ([of]); the rest take one from their id ([clothFor]).
 */
object BookCloth {
    val Red = Color(0xFFB5443A)
    val Blue = Color(0xFF2C4A7C)
    val Ochre = Color(0xFFC0831B)
    val Green = Color(0xFF2F7A68)
    val Plum = Color(0xFF6B3F69)
    val Rust = Color(0xFFB0602E)
    private val all = listOf(Blue, Red, Green, Ochre, Plum)

    /** What folders and covers offer, as stored: the folder colour ids, then more deep and light colours as "#RRGGBB". */
    val palette: List<String> = FolderColorIds + listOf("#1F7F8C", "#3E7CC9", "#6B5BB5", "#C2487E", "#6B4A35", "#3E4347",
        "#ADCDBD", "#AECFF4", "#C5BCEC", "#EDB7C7", "#F1C3A5", "#E9D48E")

    /** The cloth of a stored colour, a folder colour id or "#RRGGBB"; anything else is the first folder colour. */
    fun of(color: String): Color = when (color) {
        "blue" -> Blue; "lavender" -> Plum; "rose" -> Red; "peach" -> Rust; "sand" -> Ochre
        else -> if (PagePaper.isHex(color)) Color(0xFF000000 or color.drop(1).toLong(16)) else Green
    }

    /** [color] as it is stored; "" when it is no colour. */
    fun stored(color: String): String = when { color in FolderColorIds -> color; PagePaper.isHex(color) -> color.uppercase(); else -> "" }

    fun hex(rgb: Int): String = "#" + (rgb and 0xFFFFFF).toString(16).padStart(6, '0').uppercase()

    /** The stored value of an [argb] colour (its alpha is ignored): the palette's own where it has that very colour. */
    fun fromArgb(argb: Int): String = palette.firstOrNull { of(it).toArgb() and 0xFFFFFF == argb and 0xFFFFFF } ?: hex(argb)

    /** A check mark that shows on [cloth]: white, or ink on a light one. */
    fun markOn(cloth: Color): Color = if (cloth.luminance() > .4f) Color(0xFF1E2B28) else Color.White

    /** Always the same cloth for the same [id], on every device. */
    fun clothFor(id: String): Color = all[id.fold(7) { hash, c -> (hash * 31 + c.code) and 0x7fffffff } % all.size]
}

/**
 * Width over height of everything on the desk: a portrait page with its spine. One size for all, so a shelf reads as even
 * rows; what an item is shows in its binding, not in its size. A wide page lies whole inside it.
 */
internal const val DESK_ASPECT = .675f

/** Width of a notebook's spine as a part of its page's width. */
private const val SPINE = .085f

/** A soft shadow under a thing lying on the desk. */
private fun Modifier.resting(shape: Shape, elevation: Dp = 7.dp) = shadow(elevation, shape, clip = false,
    ambientColor = Color.Black.copy(alpha = .5f), spotColor = Color.Black.copy(alpha = .55f))

/**
 * Draws [shape] at the size [modifier] gives it, with [content] as its page or cover. [read] (0 to 1) hangs a ribbon in a book
 * that has been started; [frame] outlines a chosen one. [small] is for a line of a list: corners in proportion, and no shadow,
 * which the line would cut off.
 */
@Composable
fun DeskObject(shape: DeskShape, cloth: Color, modifier: Modifier = Modifier, read: Float = 0f, frame: Color? = null, small: Boolean = false, content: @Composable BoxScope.() -> Unit) {
    val corner = when {
        // In proportion to its size: a fixed corner made a pill of a canvas in a list.
        shape == DeskShape.Canvas -> RoundedCornerShape(13)
        small -> RoundedCornerShape(2.dp)
        else -> when (shape) {
            DeskShape.Notebook -> RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp, topEnd = 3.dp, bottomEnd = 3.dp)
            DeskShape.Cover -> BookShape
            DeskShape.Book -> RoundedCornerShape(topStart = 3.dp, bottomStart = 3.dp, topEnd = 5.dp, bottomEnd = 5.dp)
            else -> RoundedCornerShape(1.dp)
        }
    }
    val outline = if (frame != null) Modifier.border(if (small) 2.dp else 3.dp, frame, corner) else Modifier
    // White paper keeps its edge on a sheet that is nearly white.
    val paper = if (frame != null) outline else Modifier.border(.75.dp, DeskPageEdge, corner)
    val rest = if (small) Modifier else Modifier.resting(corner)
    // How far the pages under the first one show.
    val step = if (small) 1.dp else 2.dp
    Box(modifier) {
        when (shape) {
            DeskShape.Notebook -> {
                // The edges of the pages under the open one, showing at the right.
                Box(Modifier.fillMaxSize().padding(start = 6.dp).offset(x = step * 1.5f).padding(vertical = step).background(DeskPageEdge, corner))
                Row(Modifier.fillMaxSize().then(rest).clip(corner).background(Color.White).then(paper)) {
                    Spine(cloth, Modifier.weight(SPINE).fillMaxHeight())
                    Box(Modifier.weight(1f).fillMaxHeight(), content = content)
                }
            }
            DeskShape.Cover -> Box(Modifier.align(Alignment.BottomCenter).aspectRatio(1f / com.allient.folio.NotebookCovers.SHAPE)) {
                content()
                if (frame != null) Box(Modifier.matchParentSize().then(outline))
            }
            DeskShape.Canvas -> Box(Modifier.fillMaxSize().then(rest).clip(corner).background(Color.White).then(paper), content = content)
            DeskShape.Book -> Box(Modifier.fillMaxSize().then(rest).clip(corner).background(cloth).then(outline).drawWithContent {
                drawContent()
                // The hinge of a bound cover: a darker roll at the spine and a thin light beside it.
                val hinge = size.width * .06f
                drawRect(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = .28f), Color.White.copy(alpha = .16f), Color.Black.copy(alpha = .16f), Color.Transparent), 0f, hinge * 1.6f), size = Size(hinge * 1.6f, size.height))
            }, content = content)
            DeskShape.Sheets -> {
                Box(Modifier.fillMaxSize().offset(step * 2, step * 2).then(if (small) Modifier else Modifier.resting(corner, 3.dp)).background(DeskPageEdge, corner))
                Box(Modifier.fillMaxSize().offset(step, step).background(Color(0xFFF1F2F2), corner).border(.5.dp, DeskPageEdge, corner))
                Box(Modifier.fillMaxSize().then(if (small) Modifier else Modifier.resting(corner, 4.dp)).clip(corner).background(Color.White).then(paper), content = content)
            }
        }
        if (read > 0f && read < 1f) Ribbon(Modifier.align(Alignment.TopEnd).padding(end = 12.dp).width(11.dp).fillMaxHeight(.2f + .5f * read))
    }
}

internal val DeskPageEdge = Color(0xFFD3D8DA)

/** Woven cloth, darker where it rolls away from the light. */
@Composable
private fun Spine(cloth: Color, modifier: Modifier) = Canvas(modifier) {
    drawRect(Brush.horizontalGradient(listOf(lerp(cloth, Color.Black, .18f), cloth, lerp(cloth, Color.White, .12f), lerp(cloth, Color.Black, .22f))))
}

/** The marker ribbon of a book in progress; the further the reading, the longer it hangs. */
@Composable
private fun Ribbon(modifier: Modifier) = Canvas(modifier) {
    val notch = size.width * .45f
    val shape = Path().apply { lineTo(size.width, 0f); lineTo(size.width, size.height); lineTo(size.width / 2, size.height - notch); lineTo(0f, size.height); close() }
    drawPath(shape, FolioColors.Marker)
    drawLine(Color.Black.copy(alpha = .12f), Offset(size.width - .5f, 0f), Offset(size.width - .5f, size.height), 1f)
}

/** A folder's cloth as a small swatch, for lists. */
@Composable
internal fun ClothSwatch(cloth: Color, modifier: Modifier = Modifier) = Box(modifier.size(width = 13.dp, height = 18.dp).clip(RoundedCornerShape(2.5.dp)).background(cloth))
