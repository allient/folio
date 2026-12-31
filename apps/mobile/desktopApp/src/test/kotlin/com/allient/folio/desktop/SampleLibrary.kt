package com.allient.folio.desktop

import com.allient.folio.FolioArchives
import com.allient.folio.InkBlock
import com.allient.folio.InkPoint
import com.allient.folio.InkStroke
import com.allient.folio.InkText
import com.allient.folio.Notebook
import com.allient.folio.NotebookPage
import com.allient.folio.home.LibrarySettings
import com.allient.folio.home.NoteFolder
import java.io.File
import kotlin.math.sin

/** A library backup with one of everything, written by the shared code as Folio writes it. */
internal object SampleLibrary {
    val brushes = listOf("Pen", "Gel pen", "Fineliner", "Fountain pen", "Calligraphy", "Brush pen", "Marker", "Highlighter", "Pencil", "Chalk", "Spray", "Paint brush")
    private val colours = listOf(0xFF1E2B28, 0xFF2F7A68, 0xFFAE6140, 0xFF376CB1).map { it.toInt() }

    fun wave(brush: String, x: Float, y: Float, length: Float, color: Int, width: Float) = InkStroke(brush, color, width,
        (0..60).map { InkPoint(x + length * it / 60f, y + .012f * sin(it / 4f), .25f + .7f * (.5f + .5f * sin(it / 9f)), it * 8L) }, engine = "jetpack-ink-v5")

    /** [count] short strokes of handwriting size, 60 points each. */
    fun dense(count: Int, columns: Int, spread: Float = 1f) = List(count) { i ->
        val x = .05f + (i % columns) * .9f * spread / columns; val y = .04f + (i / columns) * .022f
        InkStroke("Pen", colours[i % 4], 2f, (0 until 60).map { InkPoint(x + it * .0006f * spread, y + .006f * sin(it / 3f + i), .3f + .4f * sin(it / 10f), it * 8L) }, engine = "jetpack-ink-v5")
    }

    val pens = NotebookPage(template = "lined",
        strokes = brushes.mapIndexed { i, brush -> wave(brush, .38f, .08f + i * .07f, .5f, if (brush == "Highlighter") 0x80F5C542.toInt() else colours[i % 4], if (brush in setOf("Highlighter", "Spray", "Paint brush", "Marker")) 18f else 7f) },
        texts = brushes.mapIndexed { i, brush -> InkText(text = brush, x = .08f, y = .085f + i * .07f, size = 16f) })
    val objects = NotebookPage(template = "dots",
        texts = listOf(InkText(text = "Cardiología नमस्ते 你好", x = .08f, y = .08f, size = 26f, bold = true)),
        strokes = listOf(InkStroke("Pen", colours[1], 4f, listOf(.1f to .14f, .4f to .14f, .4f to .28f, .1f to .28f, .1f to .14f).map { InkPoint(it.first, it.second, 1f) }, engine = "shape-v1", filled = true, fillColor = 0xFFC7E3D8.toInt())),
        blocks = listOf(
            InkBlock(kind = InkBlock.Sticky, x = .55f, y = .13f, width = .33f, height = .16f, text = "Remember the mitral valve", textSize = 18f),
            InkBlock(kind = InkBlock.Table, x = .08f, y = .35f, width = .84f, height = .18f, rows = listOf(1f, 1f, 1f), columns = listOf(1f, 2f, 1f), headerFill = 0xFFE3EFEA.toInt()),
            InkBlock(kind = InkBlock.Sticky, code = true, x = .08f, y = .58f, width = .84f, height = .16f, text = "fun main() {\n    println(\"Folio\") // 42\n    val n = 42\n}", textSize = 15f),
            InkBlock(kind = InkBlock.Cover, x = .08f, y = .8f, width = .4f, height = .06f)))

    val notebooks = listOf(
        Notebook(id = "heart", title = "Heart", folderId = "med", tags = listOf("exam"), pages = listOf(pens, objects, NotebookPage(paperColor = "dark", template = "grid"))),
        Notebook(id = "map", title = "Big map", infiniteCanvas = true, pages = listOf(NotebookPage(template = "inf-dots:beige:3", strokes = dense(400, 40, 4f)))),
        Notebook(id = "wide", title = "Slides", folderId = "cardio", pageAspect = .5625f, pages = listOf(NotebookPage(texts = listOf(InkText(text = "Électrocardiogramme"))))),
        Notebook(id = "gone", title = "In the trash", deletedAt = 5),
    )

    /** Three sheets long. */
    val endless = Notebook(id = "diary", title = "Diary", infiniteCanvas = true, pages = listOf(NotebookPage(template = "inf-lines:beige:3:page",
        strokes = List(12) { wave("Pen", .1f, .1f + it * .2f, .8f, colours[it % 4], 3f) })))

    fun write(directory: File, notes: List<Notebook> = notebooks): File {
        val media = File(directory, "sample-media").apply { mkdirs() }
        return File(FolioArchives(media.path, File(directory, "sample-scratch").path)
            .exportLibrary(notes, LibrarySettings(listOf(NoteFolder("med", "Medicine"), NoteFolder("cardio", "Cardiology", parentId = "med"))), emptyList()))
    }
}

fun main(args: Array<String>) {
    val target = File(args.single()).apply { parentFile.mkdirs() }
    val directory = kotlin.io.path.createTempDirectory("folio-sample").toFile()
    try { SampleLibrary.write(directory).copyTo(target, overwrite = true) } finally { directory.deleteRecursively() }
    println(target)
}
