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

    enum class Style { Cursive, Print, Notes, Marker, Hindi, Chinese }

    class Entry(val name: String, val style: Style) {
        /** The name written in the font, as a picture in the app, so the gallery shows it without a connection. */
        val preview = "fonts/previews/${name.replace(" ", "")}.webp"
    }

    /** Handwritten faces that Folio does not bundle. */
    val gallery: List<Entry> = listOf(
        Style.Cursive to "Parisienne,Allura,Alex Brush,Satisfy,Cookie,Kaushan Script,Yellowtail,Tangerine,Italianno,Marck Script," +
            "Pinyon Script,Corinthia,Playball,Mrs Saint Delafield,Mr Dafoe,Damion,Petit Formal Script,Style Script,Niconne,Norican," +
            "Arizonia,Herr Von Muellerhoff,Qwigley,MonteCarlo,Rouge Script,Rochester,Euphoria Script,Mr De Haviland,Montez,Imperial Script," +
            "WindSong,Clicker Script,Ephesis",
        Style.Print to "Short Stack,Mali,Itim,Sriracha,Comic Neue,Coming Soon,Schoolbell,Gaegu,Amatic SC,Sue Ellen Francisco," +
            "Pangolin,Shantell Sans,Playpen Sans,Klee One,Fuzzy Bubbles,Grandstander,Hi Melody,Patrick Hand SC,Delius Swash Caps,Chilanka," +
            "Crafty Girls,Walter Turncoat,Unkempt,Gamja Flower,Borel",
        Style.Notes to "Homemade Apple,Reenie Beanie,La Belle Aurore,Zeyada,Over the Rainbow,Just Another Hand,Gloria Hallelujah,Nanum Pen Script,Bad Script," +
            "Annie Use Your Telescope,Kristi,Dawning of a New Day,Calligraffitti,Give You Glory,Waiting for the Sunrise," +
            "Just Me Again Down Here,Loved by the King,The Girl Next Door,Shadows Into Light Two,Beth Ellen,Mansalva,Delicious Handrawn," +
            "Swanky and Moo Moo,Grape Nuts,Sedgwick Ave,Square Peg",
        Style.Marker to "Permanent Marker,Rock Salt,Caveat Brush,Lobster,Knewave,Cabin Sketch," +
            "Nanum Brush Script,Leckerli One,Grand Hotel,Love Ya Like A Sister",
        Style.Hindi to "Amita,Tillana",
        Style.Chinese to "Ma Shan Zheng,Long Cang,Zhi Mang Xing,Liu Jian Mao Cao",
    ).flatMap { (style, names) -> names.split(',').map { Entry(it, style) } }

    sealed interface Answer {
        class Found(val uri: Uri) : Answer
        /** No font with that name; Play services also says this for one it has not cached while there is no connection. */
        data object Unknown : Answer
        /** No connection, or a device without Google Play services. */
        data object Unavailable : Answer
    }

    /** A family name as typed, made safe for the query: letters, digits and single spaces. */
    fun cleanName(typed: String): String = typed.replace(Regex("[^\\p{L}\\p{N} ]+"), " ").replace(Regex(" +"), " ").trim().take(60)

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
