package com.allient.folio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.inset
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** Draws every cover; the sheet for looking at them is `shared/build/cover-previews/covers.png`. */
class CoverArtTest {
    private fun draw(width: Int, height: Int, content: DrawScope.() -> Unit): Image {
        val scene = ImageComposeScene(width, height) { Canvas(Modifier.fillMaxSize(), content) }
        return try { scene.render() } finally { scene.close() }
    }

    private fun painting(cover: String) = kotlinx.coroutines.runBlocking { com.allient.folio.home.CoverPictures.painting(cover) }

    private fun pixels(cover: String): List<Int> {
        val bitmap = Bitmap.makeFromImage(painting(cover).let { picture -> draw(60, 84) { drawCoverArt(cover, picture) } })
        return (0 until bitmap.height).flatMap { y -> (0 until bitmap.width).map { x -> bitmap.getColor(x, y) } }
    }

    @Test
    fun everyCoverFillsItsBookAndIsItsOwn() {
        val drawn = NotebookCovers.all.map { cover -> pixels(cover).also { assertEquals(0, it.count { pixel -> pixel ushr 24 != 255 }, "$cover has holes") } }
        assertEquals(drawn.size, drawn.toSet().size, "Two covers look the same")
        // Nothing random: a cover that changed between two drawings would flicker in the library.
        NotebookCovers.onShelf("art").forEach { assertEquals(pixels(it), pixels(it), it) }
    }

    @Test
    fun previewSheet() {
        val columns = 14; val width = 200; val height = (width * NotebookCovers.SHAPE).toInt(); val gap = 16
        val rows = (NotebookCovers.all.size + columns - 1) / columns
        val sheetWidth = columns * (width + gap); val sheetHeight = rows * (height + gap)
        val paintings = NotebookCovers.all.associateWith(::painting)
        NotebookCovers.PAINTINGS.forEach { assertEquals(720, paintings["art:$it"]?.width, "$it cannot be read") }
        val sheet = draw(sheetWidth, sheetHeight) {
            NotebookCovers.all.forEachIndexed { i, cover ->
                val left = (i % columns) * (width + gap); val top = (i / columns) * (height + gap)
                inset(left.toFloat(), top.toFloat(), (sheetWidth - left - width).toFloat(), (sheetHeight - top - height).toFloat()) { drawCoverArt(cover, paintings[cover]) }
            }
        }
        File("build/cover-previews").apply { mkdirs() }.resolve("covers.png").writeBytes(sheet.encodeToData(EncodedImageFormat.PNG)!!.bytes)
    }
}
