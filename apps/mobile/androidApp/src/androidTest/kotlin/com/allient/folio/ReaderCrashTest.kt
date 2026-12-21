package com.allient.folio

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CancellationException

/** Crashes reported from the Play Console. */
@RunWith(AndroidJUnit4::class)
class ReaderCrashTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun aPdfClosedWhileAPageIsStillAskedForCancelsInsteadOfCrashing() = runBlocking {
        // Lenovo Idea Tab Plus: IllegalStateException "Check failed" in PdfReaderSession.aspect, from the page list.
        PDFBoxResourceLoader.init(context.applicationContext)
        val file = File.createTempFile("closed", ".pdf", context.cacheDir)
        PDDocument().use { it.addPage(PDPage(PDRectangle(600f, 800f))); it.save(file) }
        try {
            val session = PdfReaderSession(file)
            assertEquals(.75f, session.aspect(0), .001f)
            session.close()
            assertThrows(CancellationException::class.java) { session.aspect(0) }
            assertThrows(CancellationException::class.java) { session.render(0, 200) }
            var crashed: Throwable? = null
            val job = SupervisorJob()
            launch(job + CoroutineExceptionHandler { _, error -> crashed = error }) {
                withContext(Dispatchers.IO) { session.aspect(0) }
                fail("Nothing runs after the closed session")
            }.join()
            job.cancel()
            assertNull("A closed book is not a crash", crashed)
        } finally { file.delete() }
    }

    @Test fun anEpubProgressThatIsNotANumberIsNoProgress() {
        // Redmi Note 8: "current must not be NaN" from the progress bar; Readium gave NaN for the book's progression.
        assertEquals(0.0, epubFraction(Double.NaN, null), 0.0)
        assertEquals(.4, epubFraction(Double.NaN, .4), 0.0)
        assertEquals(.25, epubFraction(.25, .9), 0.0)
        assertEquals(0.0, epubFraction(null, Double.POSITIVE_INFINITY), 0.0)
        assertEquals(1.0, epubFraction(1.2, null), 0.0)
        assertEquals(0.0, epubFraction(null, null), 0.0)
    }

    @Test
    fun aFileWhoseProviderFailsIsNotAReaderDocumentInsteadOfACrash() {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        // Folio's own FileProvider refuses a path it does not serve: the same kind of failure another app's provider sent.
        val broken = android.net.Uri.parse("content://${context.packageName}.files/nowhere/missing.pdf")
        org.junit.Assert.assertFalse(isReaderDocument(context, broken))
        // An app that is not installed at all.
        org.junit.Assert.assertFalse(isReaderDocument(context, android.net.Uri.parse("content://com.allient.missing.provider/file")))
    }
}
