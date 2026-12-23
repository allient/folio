package com.allient.folio

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.core.provider.FontRequest
import androidx.core.provider.FontsContractCompat

/**
 * Free fonts from Google Fonts through Google Play services (Android's Downloadable Fonts): Play services downloads and
 * caches the file, and Google learns only the font's name. Nothing is asked for until the person picks a font.
 */
internal object GoogleFonts {
    const val SITE = "https://fonts.google.com/"

    sealed interface Answer {
        class Found(val uri: Uri) : Answer
        /** No font with that name; Play services also says this for one it has not cached while there is no connection. */
        data object Unknown : Answer
        /** No connection, or a device without Google Play services. */
        data object Unavailable : Answer
    }

    /** Blocks while Play services downloads a font it has not cached. */
    fun fetch(context: Context, family: String, weight: Int = 400): Answer {
        val request = FontRequest(PROVIDER_AUTHORITY, PROVIDER_PACKAGE, "name=$family&weight=$weight", R.array.com_google_android_gms_fonts_certs)
        val result = try { FontsContractCompat.fetchFonts(context, null, request) } catch (error: Exception) {
            if (error is java.util.concurrent.CancellationException) throw error
            Log.w("GoogleFonts", "Font provider unavailable: ${error.javaClass.simpleName}")
            return Answer.Unavailable
        }
        if (result.statusCode != FontsContractCompat.FontFamilyResult.STATUS_OK) return Answer.Unavailable
        val fonts = result.fonts.orEmpty()
        fonts.firstOrNull { it.resultCode == FontsContractCompat.Columns.RESULT_CODE_OK }?.let { return Answer.Found(it.uri) }
        // An empty answer says nothing about the name.
        return if (fonts.any { it.resultCode == FontsContractCompat.Columns.RESULT_CODE_FONT_NOT_FOUND || it.resultCode == FontsContractCompat.Columns.RESULT_CODE_MALFORMED_QUERY }) Answer.Unknown
        else Answer.Unavailable
    }

    private const val PROVIDER_AUTHORITY = "com.google.android.gms.fonts"
    private const val PROVIDER_PACKAGE = "com.google.android.gms"
}

internal val FontGallery.Entry.preview get() = "fonts/previews/$sample.webp"
