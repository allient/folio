package android.print

import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import java.io.File

/**
 * Writes a [PrintDocumentAdapter] (such as `WebView.createPrintDocumentAdapter`) straight to a PDF file, without the
 * system print dialog. It lives in `android.print` because the layout and write callbacks have package-private
 * constructors. Call on the main thread; [done] runs there with null on success or the failure.
 */
class PdfPrinter(private val attributes: PrintAttributes) {
    fun print(adapter: PrintDocumentAdapter, target: File, cancel: CancellationSignal, done: (Throwable?) -> Unit) {
        var finished = false
        fun finish(error: Throwable?) {
            if (finished) return
            finished = true
            runCatching { adapter.onFinish() }
            done(error)
        }
        try {
            adapter.onStart()
            adapter.onLayout(null, attributes, cancel, object : PrintDocumentAdapter.LayoutResultCallback() {
                override fun onLayoutFinished(info: PrintDocumentInfo, changed: Boolean) {
                    val output = try {
                        ParcelFileDescriptor.open(target, ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE or ParcelFileDescriptor.MODE_READ_WRITE)
                    } catch (error: Exception) { finish(error); return }
                    adapter.onWrite(arrayOf(PageRange.ALL_PAGES), output, cancel, object : PrintDocumentAdapter.WriteResultCallback() {
                        override fun onWriteFinished(pages: Array<out PageRange>) { runCatching { output.close() }; finish(null) }
                        override fun onWriteFailed(error: CharSequence?) { runCatching { output.close() }; finish(IllegalStateException("Print write failed: $error")) }
                        override fun onWriteCancelled() { runCatching { output.close() }; finish(IllegalStateException("Print write cancelled")) }
                    })
                }
                override fun onLayoutFailed(error: CharSequence?) = finish(IllegalStateException("Print layout failed: $error"))
                override fun onLayoutCancelled() = finish(IllegalStateException("Print layout cancelled"))
            }, Bundle())
        } catch (error: Exception) { finish(error) }
    }
}
