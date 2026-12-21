package com.allient.folio

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Dark pages keep picture colours (issue #31): where pictures sit on a page, and which ones still turn dark. */
@RunWith(AndroidJUnit4::class)
class PdfImageRegionsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun assertRect(expected: RectF, actual: RectF) {
        assertEquals(expected.left, actual.left, .002f); assertEquals(expected.top, actual.top, .002f)
        assertEquals(expected.right, actual.right, .002f); assertEquals(expected.bottom, actual.bottom, .002f)
    }

    private fun pdf(build: (PDDocument) -> Unit): File {
        PDFBoxResourceLoader.init(context.applicationContext)
        val file = File.createTempFile("image-regions", ".pdf", context.cacheDir)
        PDDocument().use { document -> build(document); document.save(file) }
        return file
    }

    private fun picture(document: PDDocument) = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).let { bitmap ->
        bitmap.eraseColor(Color.rgb(200, 40, 40))
        LosslessFactory.createFromImage(document, bitmap).also { bitmap.recycle() }
    }

    @Test fun findsPicturesButNotScannedPagesOrText() {
        val file = pdf { document ->
            // Page 1: text and a photo at (100, 500), 200 x 100 points, on a 600 x 800 page.
            val first = PDPage(PDRectangle(600f, 800f)); document.addPage(first)
            PDPageContentStream(document, first).use { content ->
                content.beginText(); content.setFont(PDType1Font.HELVETICA, 12f); content.newLineAtOffset(50f, 700f); content.showText("Text stays dark"); content.endText()
                content.drawImage(picture(document), 100f, 500f, 200f, 100f)
            }
            // Page 2: a scan, one picture over the whole page.
            val second = PDPage(PDRectangle(600f, 800f)); document.addPage(second)
            PDPageContentStream(document, second).use { it.drawImage(picture(document), 0f, 0f, 600f, 800f) }
            // Page 3: the photo inside a form, as many PDFs place them.
            val third = PDPage(PDRectangle(600f, 800f)); document.addPage(third)
            val form = com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject(document).apply { bBox = PDRectangle(600f, 800f); resources = com.tom_roush.pdfbox.pdmodel.PDResources() }
            PDPageContentStream(document, form, form.contentStream.createOutputStream()).use { it.drawImage(picture(document), 300f, 0f, 300f, 200f) }
            PDPageContentStream(document, third).use { it.drawForm(form) }
        }
        PdfImageRegions(file, null).use { regions ->
            val first = regions.regions(0)
            assertEquals(1, first.size)
            assertRect(RectF(100f / 600f, .25f, 300f / 600f, .375f), first.single())
            assertSame(first, regions.known(0))
            assertTrue(regions.regions(1).isEmpty())
            assertRect(RectF(.5f, .75f, 1f, 1f), regions.regions(2).single())
            assertTrue(regions.regions(9).isEmpty())
        }
        file.delete()
    }

    @Test fun regionsFollowTheCropBoxAndRotation() {
        val box = listOf(floatArrayOf(110f, 520f, 310f, 620f))
        // Crop box from (10, 20), 600 x 800: the picture is at 100..300 across and 0.25..0.375 down, then turned with the page.
        assertRect(RectF(100f / 600f, .25f, .5f, .375f), PdfImageRegions.pageFractions(box, 10f, 20f, 600f, 800f, 0).single())
        assertRect(RectF(.625f, 100f / 600f, .75f, .5f), PdfImageRegions.pageFractions(box, 10f, 20f, 600f, 800f, 90).single())
        assertRect(RectF(.5f, .625f, 500f / 600f, .75f), PdfImageRegions.pageFractions(box, 10f, 20f, 600f, 800f, 180).single())
        assertRect(RectF(.25f, .5f, .375f, 500f / 600f), PdfImageRegions.pageFractions(box, 10f, 20f, 600f, 800f, -90).single())
    }

    @Test fun unreadableFileGivesNoRegions() {
        val file = File.createTempFile("broken", ".pdf", context.cacheDir).apply { writeText("not a pdf") }
        PdfImageRegions(file, null).use { assertTrue(it.regions(0).isEmpty()) }
        file.delete()
    }
}
