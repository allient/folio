package com.allient.folio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** Pictures between a website and the note: one the person picked on a page, and the page of the note they chose to send. */
internal object WebPictures {
    const val MAX_BYTES = 20 * 1024 * 1024
    private const val MAX_SIDE = 2560
    private const val QUALITY = 70
    private const val TIMEOUT = 15_000

    private fun folder(context: Context) = File(context.cacheDir, "exports/web").apply { mkdirs() }
    private fun share(context: Context, file: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)

    /**
     * Removes what earlier uses left: pictures an import is done with (it may still be reading a new one), and with
     * [pages] the pictures of the note a website was given, which it may read long after they were chosen.
     */
    fun clean(context: Context, pages: Boolean) {
        folder(context).listFiles()?.filter { if (it.isDirectory) pages else System.currentTimeMillis() - it.lastModified() > 60_000 }?.forEach { it.deleteRecursively() }
    }

    /** The picture at [address], made small enough for a note (at most 2560 px), as a file to import. Blocking. */
    fun fetch(context: Context, address: String, agent: String?): Uri {
        val bytes = when {
            address.startsWith("data:image/", ignoreCase = true) -> inline(address)
            webLink(address) == WebLink.Open -> download(address, agent)
            else -> throw UserInputException(R.string.web_picture_failed, "Not a picture address.")
        }
        return save(context, bytes)
    }

    private fun inline(address: String): ByteArray {
        val (head, data) = address.split(',', limit = 2).let { it.first() to it.getOrElse(1) { "" } }
        if (data.length > MAX_BYTES / 3 * 4) tooBig()
        if (!head.endsWith(";base64", ignoreCase = true)) throw UserInputException(R.string.web_picture_failed, "Not a picture.")
        return try { Base64.decode(data, Base64.DEFAULT) } catch (_: IllegalArgumentException) { throw UserInputException(R.string.web_picture_failed, "Not a picture.") }
    }

    /** Over https only (a redirect to http is not followed), without the browser's cookies. */
    private fun download(address: String, agent: String?): ByteArray {
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT; connection.readTimeout = TIMEOUT
            connection.setRequestProperty("Accept", "image/*")
            agent?.let { connection.setRequestProperty("User-Agent", it) }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw UserInputException(R.string.web_picture_failed, "No picture there.")
            if (connection.contentLengthLong > MAX_BYTES) tooBig()
            return connection.inputStream.use(::limited)
        } finally { connection.disconnect() }
    }

    internal fun limited(input: InputStream, limit: Int = MAX_BYTES): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) return out.toByteArray()
            if (out.size() + read > limit) tooBig()
            out.write(buffer, 0, read)
        }
    }

    private fun tooBig(): Nothing = throw UserInputException(R.string.web_picture_too_big, "The picture is too big.")

    internal fun save(context: Context, bytes: ByteArray): Uri {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw UserInputException(R.string.web_picture_failed, "Not a picture.")
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?.let { NotebookImageStore.upright(it) { androidx.exifinterface.media.ExifInterface(bytes.inputStream()) } }
            ?: throw UserInputException(R.string.web_picture_failed, "Not a picture.")
        val scale = minOf(1f, MAX_SIDE.toFloat() / maxOf(decoded.width, decoded.height))
        val fitted = if (scale == 1f) decoded else Bitmap.createScaledBitmap(decoded, (decoded.width * scale).toInt().coerceAtLeast(1), (decoded.height * scale).toInt().coerceAtLeast(1), true)
        try {
            clean(context, pages = false)
            // A diagram with a clear background stays clear: JPEG would paint it black.
            val clear = fitted.hasAlpha()
            val file = File.createTempFile("picture-", if (clear) ".png" else ".jpg", folder(context))
            file.outputStream().use { fitted.compress(if (clear) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, QUALITY, it) }
            return share(context, file)
        } finally {
            if (fitted !== decoded) fitted.recycle()
            decoded.recycle()
        }
    }

    /** A picture of [page] for a website that asked for a file. Its name says nothing about the note. Blocking. */
    fun ofPage(context: Context, files: NotebookFiles, note: Notebook, page: NotebookPage): Uri {
        val picture = files.pagePicture(note, page, 1f)
        try {
            val file = File(File(folder(context), java.util.UUID.randomUUID().toString()).apply { mkdirs() }, "page.png")
            file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
            return share(context, file)
        } finally { picture.recycle() }
    }
}
