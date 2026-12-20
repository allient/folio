package com.allient.folio

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.Image
import org.jetbrains.skia.Paint
import org.jetbrains.skia.TextLine
import platform.Foundation.NSData
import platform.Foundation.create

private val typeface by lazy { FontMgr.default.matchFamilyStyle("Helvetica", FontStyle.NORMAL) }

internal fun iosPageCanvas(canvas: androidx.compose.ui.graphics.Canvas) = ComposePageCanvas(canvas) { text, x, y, paint ->
    val font = Font(typeface, paint.textSize).apply { isEmboldened = paint.isFakeBoldText }
    val line = TextLine.make(text, font)
    val start = if (paint.textAlign == PaintAlign.CENTER) x - line.width / 2f else x
    canvas.nativeCanvas.drawTextLine(line, start, y, Paint().apply { color = paint.color })
}

/** A page's paper and template filling [modifier]. */
@Composable
internal fun IosPaper(template: String, paperColor: String, modifier: Modifier) {
    Canvas(modifier) { drawIntoCanvas { iosPageCanvas(it).drawPaper(template, paperColor, size.width, size.height) } }
}

/** The same paper as a PNG, for the native notebook screen. */
@OptIn(ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)
fun paperPng(template: String, paperColor: String, width: Int, height: Int): NSData {
    val bitmap = ImageBitmap(width, height)
    iosPageCanvas(Canvas(bitmap)).drawPaper(template, paperColor, width.toFloat(), height.toFloat())
    val bytes = Image.makeFromBitmap(bitmap.asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)!!.bytes
    return bytes.usePinned { NSData.create(bytes = it.addressOf(0), length = bytes.size.toULong()) }
}

/** Whether ink should be shown for dark paper (the stored colour does not change). */
fun paperIsDark(paperColor: String): Boolean = PagePaper.dark(paperColor)

/** How a stored colour reads on this paper: the default dark ink turns light on dark paper. */
fun inkOnPaper(paperColor: String, color: Int): Int = PagePaper.inkOn(paperColor, color)

/** The templates a page can take, in the catalog's order. Infinite canvas patterns are left out. */
fun pageTemplates(): List<NotebookTemplate> = NotebookTemplateCatalog.all.filterNot { it.id.startsWith("inf-") }
fun paperPresets(): List<PaperPreset> = PagePaper.presets
