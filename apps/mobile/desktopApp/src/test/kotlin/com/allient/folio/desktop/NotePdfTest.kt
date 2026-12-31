package com.allient.folio.desktop

import org.jetbrains.skia.Image
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class NotePdfTest {
    private fun pdf(id: String, vararg pages: Int) = ByteArrayOutputStream().also { NotePdf.write(SampleLibrary.notebooks.first { it.id == id }, pages.toList().ifEmpty { null }, it) }.toByteArray()
        .also { File("build/screens").apply { mkdirs() }.resolve("$id${pages.joinToString("")}.pdf").writeBytes(it) }.toString(Charsets.ISO_8859_1)
    private fun sizes(pdf: String) = Regex("""/MediaBox \[0 0 ([\d.]+) ([\d.]+)]""").findAll(pdf).map { it.groupValues[1].toFloat() to it.groupValues[2].toFloat() }.toList()

    @Test fun everyPageIsThereAndEveryObjectIsWhereTheTableSays() {
        val pdf = pdf("heart")
        assertEquals(3, sizes(pdf).size); assertTrue("/Count 3" in pdf)
        val table = pdf.substringAfterLast("startxref\n").substringBefore('\n').toInt()
        val lines = pdf.substring(table).lines()
        assertEquals("xref", lines[0])
        lines.drop(3).takeWhile { it.endsWith("n ") }.also { assertEquals(11, it.size) }.forEachIndexed { index, line -> assertTrue(pdf.startsWith("${index + 1} 0 obj", line.take(10).toInt())) }
        // The first page's picture is the page: dark ink on white.
        val length = Regex("""/Length (\d+) >>\nstream\n""").find(pdf)!!
        val picture = Image.makeFromEncoded(pdf.substring(length.range.last + 1, length.range.last + 1 + length.groupValues[1].toInt()).toByteArray(Charsets.ISO_8859_1))
        assertEquals(2400, picture.width)
    }

    @Test fun anEndlessPageHasASheetForEachPageHeight() {
        val pdf = ByteArrayOutputStream().also { NotePdf.write(SampleLibrary.endless, null, it) }.toString(Charsets.ISO_8859_1)
        assertEquals(3, sizes(pdf).size); assertEquals(1, sizes(pdf).toSet().size)
        sizes(pdf).first().let { (width, height) -> assertEquals(1.6f, height / width, .01f) }
    }

    @Test fun aFailureLeavesThePdfThatWasThere() {
        val folder = java.nio.file.Files.createTempDirectory("folio-pdf").toFile()
        try {
            val target = File(folder, "Heart.pdf").apply { writeText("before") }; val note = SampleLibrary.notebooks.first { it.id == "heart" }
            var checks = 0
            assertFailsWith<IllegalStateException> { NotePdf.save(note, null, target, { check(++checks < 3) }) { } }
            assertEquals("before", target.readText()); assertEquals(listOf(target), folder.listFiles()!!.toList())
            NotePdf.save(note, listOf(1), target, { }) { }
            assertTrue(target.readText(Charsets.ISO_8859_1).startsWith("%PDF")); assertEquals(1, folder.listFiles()!!.size)
        } finally { folder.deleteRecursively() }
    }

    @Test fun pagesAreTickedAndNamedAsPeopleWriteThem() {
        assertEquals("1-3, 5, 8-9", pageRanges(listOf(0, 1, 2, 4, 7, 8))); assertEquals("", pageRanges(emptyList()))
        assertEquals(setOf(3), tick(emptySet(), 3)); assertEquals(emptySet(), tick(setOf(3), 3))
        assertEquals(setOf(1, 2, 3, 4), tick(setOf(1), 4, 1)); assertEquals(setOf(1), tick(setOf(1, 2, 3, 4), 2, 4))
    }

    @Test fun onePageWidePagesAndAnInfiniteCanvasKeepTheirShape() {
        assertEquals(1, sizes(pdf("heart", 1)).size); assertEquals(2, sizes(pdf("heart", 0, 2)).size)
        sizes(pdf("wide")).single().let { (w, h) -> assertTrue(abs(h / w - .5625f) < .001f) }
        val (w, h) = sizes(pdf("map")).single()
        assertTrue(w > 595 && h > 10)
    }
}
