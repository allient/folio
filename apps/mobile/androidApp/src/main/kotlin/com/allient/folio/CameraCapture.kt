package com.allient.folio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

/** Photos taken from the editor: the camera writes a full-size file, which is shrunk before it joins the notebook. */
internal object CameraCapture {
    private const val QUALITY = 70
    private const val MAX_SIDE = 2560

    private fun folder(context: Context) = File(context.cacheDir, "exports/camera").apply { mkdirs() }
    private fun shot(context: Context) = File(folder(context), "shot.jpg")
    private fun share(context: Context, file: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)

    /** Where the camera app should write. */
    fun target(context: Context): Uri = share(context, shot(context).apply { delete() })

    /** Deletes a photo [compressed] returned once it has been used or dropped. Only files of the camera folder are touched. */
    fun discard(context: Context, photo: Uri) {
        val name = photo.lastPathSegment?.substringAfterLast('/') ?: return
        File(folder(context), name).takeIf { it.name.startsWith("photo-") && it.parentFile?.canonicalPath == folder(context).canonicalPath }?.delete()
    }

    /** The taken photo as an upright JPEG (quality 70, longest side at most 2560 px), or null if it can't be read. Blocking. */
    fun compressed(context: Context): Uri? = try {
        val source = shot(context)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
        BitmapFactory.decodeFile(source.path, BitmapFactory.Options().apply { inSampleSize = sample })?.let { decoded ->
            // Cameras often store the picture sideways and note the turn in EXIF; bake it in, since re-encoding drops EXIF.
            val turn = when (ExifInterface(source.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
            val scale = minOf(1f, MAX_SIDE.toFloat() / maxOf(decoded.width, decoded.height))
            val upright = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, Matrix().apply { setScale(scale, scale); postRotate(turn) }, true)
            // A fresh name per photo, so an import still reading the previous one is not overwritten.
            folder(context).listFiles()?.filter { it.name.startsWith("photo-") && System.currentTimeMillis() - it.lastModified() > 60_000 }?.forEach { it.delete() }
            val photo = File(folder(context), "photo-${System.currentTimeMillis()}.jpg")
            photo.outputStream().use { upright.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }
            if (upright !== decoded) upright.recycle()
            decoded.recycle()
            source.delete()
            share(context, photo)
        }
    } catch (error: Exception) {
        AppAnalytics.recordError(error, "camera_photo")
        null
    } catch (error: OutOfMemoryError) {
        null
    }
}
